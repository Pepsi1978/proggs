using System.Globalization;
using System.Text;

namespace JarvisWindows;

/// <summary>Dynamisches Antwortdesign (experimentell) nach Google A2UI, wie am Handy (ab 1.8.1036) und am Mac (1.0.92): Ein eigener
/// Gestalter-Schritt beschreibt nach der fertigen Textantwort eine Darstellung als flache Liste von Bausteinen mit Kennungen (A2UI-Nachricht
/// `updateComponents`, Protokoll v0.9). Dieser Prüfer ist die Schranke davor; gespeichert wird nur die geprüfte, kanonische Form
/// (`Kanonisch`) an der Nachricht. Gezeichnet wird am PC mit dem eigenen WPF-Renderer (DynamischeAntwort.cs).
///
/// Sicherheit: nur die Bausteine aus `Erlaubt`, reine Anzeige ohne Knöpfe, Aktionen, Datenbindung oder Code. Unbekannte oder
/// fehlerhafte Bausteine und fehlende Kinder fallen einzeln heraus (`Pruefung.Ausgelassen`); Zyklen, überschrittene Grenzen oder
/// ein danach leeres Layout machen es ganz ungültig, die App zeigt dann den bisherigen Text.</summary>
public static class A2uiLayout
{
    public const string Protokoll = "v0.9";
    public const string Flaeche = "antwort";
    /// <summary>Kennung des Jarvis-Katalogs (Grundkatalog-Anzeige plus eigene Bausteine), wie A2UI sie in createSurface erwartet.</summary>
    public const string Katalog = "https://jarvis.frank.de/a2ui/catalogs/antwort/v1";

    /// <summary>Die Bausteine des Jarvis-Katalogs: A2UI-Grundkatalog (nur Anzeige) plus Tabelle, Diagramm (Balken, Linie, Kreis, Ring),
    /// Kennzahl, Fortschritt, Plakette, Merkmale, Hinweis, Quelle; Card trägt optional einen farbigen Ton.</summary>
    public static readonly HashSet<string> Erlaubt = new() { "Text", "Image", "Row", "Column", "List", "Card", "Divider", "Table", "Chart", "Metric", "Progress", "Badge", "KeyValue", "Callout", "Source" };

    private const int MaxBausteine = 300;
    private const int MaxTiefe = 10;
    private const int MaxText = 2_000;
    private const int MaxZeichenGesamt = 40_000;
    private const int MaxKinder = 40;
    private const int MaxSpalten = 12;
    private const int MaxZeilen = 80;
    private const int MaxPunkte = 48;
    private const int MaxReihen = 5;
    private const int MaxUrl = 2_000;

    public enum TextArt { H1, H2, H3, H4, H5, Body, Caption }
    public enum BildArt { Icon, Avatar, Klein, Mittel, Gross, Kopf }
    public enum DiagrammArt { Balken, Linie, Kreis, Ring }
    public enum Trend { Hoch, Runter, Gleich }
    /// <summary>Bedeutungsfarben statt freier Farbwerte: So passen sie im hellen wie im dunklen Design.</summary>
    public enum Ton { Info, Positiv, Warnung, Negativ, Akzent, Neutral }
    public sealed record Reihe(string Name, IReadOnlyList<double> Werte);

    private static string Roh(TextArt a) => a.ToString().ToLowerInvariant();
    private static string Roh(DiagrammArt a) => a switch { DiagrammArt.Linie => "line", DiagrammArt.Kreis => "pie", DiagrammArt.Ring => "donut", _ => "bar" };
    private static string Roh(Trend t) => t switch { Trend.Hoch => "up", Trend.Runter => "down", _ => "flat" };
    public static string Roh(Ton t) => t switch
    {
        Ton.Positiv => "positive", Ton.Warnung => "warning", Ton.Negativ => "negative", Ton.Akzent => "accent", Ton.Info => "info", _ => "neutral",
    };

    /// <summary>Ein geprüfter Baustein. Nur diese Typen kann der Renderer zeichnen.</summary>
    public abstract record Knoten
    {
        public sealed record Text(string Inhalt, TextArt Art) : Knoten;
        public sealed record Bild(string Url, string Beschreibung, BildArt Art) : Knoten;
        public sealed record Zeile(IReadOnlyList<Knoten> Kinder) : Knoten;
        public sealed record Spalte(IReadOnlyList<Knoten> Kinder) : Knoten;
        public sealed record Liste(IReadOnlyList<Knoten> Kinder, bool Waagerecht) : Knoten;
        /// <summary>Ton null = neutrale Glaskarte, sonst farbig hinterlegt.</summary>
        public sealed record Karte(Knoten Kind, Ton? Ton) : Knoten;
        public sealed record Trenner : Knoten;
        public sealed record Tabelle(IReadOnlyList<string> Spalten, IReadOnlyList<IReadOnlyList<string>> Zeilen) : Knoten;
        public sealed record Diagramm(DiagrammArt Art, string Titel, IReadOnlyList<string> Beschriftungen, IReadOnlyList<Reihe> Reihen, string Einheit) : Knoten;
        public sealed record Kennzahl(string Wert, string Bezeichnung, string Zusatz, Trend? Trend, Ton? Ton) : Knoten;
        /// <summary>Wert von Max als Balken oder Ring (Zielerreichung, Erholung, Akku …).</summary>
        public sealed record Fortschritt(string Bezeichnung, double Wert, double Max, string Zusatz, Ton? Ton, bool Ring) : Knoten;
        /// <summary>Kleine farbige Marke („Unter Ziel“, „Gut“).</summary>
        public sealed record Plakette(string Inhalt, Ton Ton) : Knoten;
        /// <summary>Paare aus Bezeichnung und Wert.</summary>
        public sealed record Merkmale(IReadOnlyList<(string Bezeichnung, string Wert)> Eintraege) : Knoten;
        public sealed record Hinweis(string Inhalt, Ton Ton) : Knoten;
        public sealed record Quelle(string Titel, string Url) : Knoten;
        /// <summary>Nur beim Entstehen (`PruefenTeil`): ein schon genannter, aber noch nicht geschriebener Baustein. Nie gespeichert.</summary>
        public sealed record Platzhalter : Knoten;
    }

    /// <summary>Ganz = verletzt eine Grenze (Tiefe, Zyklus, Menge): kostet das ganze Layout, sonst nur den einen Baustein.</summary>
    private sealed class Ungueltig : Exception
    {
        public bool Ganz { get; }
        public Ungueltig(string grund, bool ganz = false) : base(grund) { Ganz = ganz; }
    }

    /// <summary>Ergebnis von `Pruefen`: das Layout oder der Grund, warum es nicht gezeichnet wird; Ausgelassen = einzeln verworfene Bausteine.</summary>
    public sealed record Pruefung(Knoten? Wurzel, string Grund, IReadOnlyList<string> Ausgelassen)
    {
        public Pruefung(Knoten? wurzel, string grund) : this(wurzel, grund, Array.Empty<string>()) { }
    }

    /// <summary>Liest das gespeicherte Layout; null = nicht vorhanden, ungültig oder nicht unterstützt (dann bleibt es beim Text).</summary>
    public static Knoten? Lesen(string? roh) => Pruefen(roh).Wurzel;

    private static readonly object GemerktSperre = new();
    private static readonly Dictionary<string, Knoten?> GemerktJe = new();
    private static readonly Queue<string> GemerktReihenfolge = new();

    /// <summary>Ein gespeichertes Layout zum Zeichnen: nur die kanonische Form (createSurface mit dem Jarvis-Katalog), je Layout nur einmal
    /// je Prozess geprüft (Scrollen durch lange Chats prüft nicht jedes Mal neu).</summary>
    public static Knoten? LesenGespeichert(string roh)
    {
        if (!IstKanonisch(roh)) return null;
        lock (GemerktSperre) { if (GemerktJe.TryGetValue(roh, out var k)) return k; }
        var neu = Lesen(roh);
        lock (GemerktSperre)
        {
            if (!GemerktJe.ContainsKey(roh)) GemerktReihenfolge.Enqueue(roh);
            GemerktJe[roh] = neu;
            while (GemerktReihenfolge.Count > 64) GemerktJe.Remove(GemerktReihenfolge.Dequeue());
        }
        return neu;
    }

    private static bool IstKanonisch(string roh)
    {
        var t = roh.TrimStart();
        return t.StartsWith('[') && roh.Contains("\"createSurface\"") && (roh.Contains(Katalog) || roh.Contains(Katalog.Replace("/", "\\/")));
    }

    /// <summary>Zwischenstand beim Entstehen: die bisher vollständig geschriebenen Bausteine, ab „root“ gebaut. Genannte, aber noch fehlende
    /// Kinder werden `Platzhalter`, damit eine Reihe nicht von einer auf drei Karten springt. Dieselben Prüfungen wie `Pruefen`
    /// (Adressen nur mit adresseErlaubt); null = noch kein root oder (noch) ungültig.</summary>
    public static Knoten? PruefenTeil(List<object?> bausteine, Func<string, bool> adresseErlaubt)
    {
        try { return new Leser(bausteine, adresseErlaubt, teilweise: true).Wurzel(); }
        catch (Exception) { return null; }
    }

    /// <summary>Prüft ein Layout. adresseErlaubt (nur beim Entstehen der Antwort): Bilder und Quellen, deren Adresse nicht wörtlich in einem
    /// Werkzeug-Ergebnis oder in Franks Frage stand, fallen heraus; leere Container danach ebenso.</summary>
    public static Pruefung Pruefen(string? roh, Func<string, bool>? adresseErlaubt = null)
    {
        if (roh == null || roh.Trim().Length == 0) return new Pruefung(null, "kein Layout");
        if (roh.Length > 200_000) return new Pruefung(null, "zu groß");
        try
        {
            var leser = new Leser(BausteineAus(roh), adresseErlaubt);
            var w = leser.Wurzel();
            return new Pruefung(w, "", leser.Ausgelassen);
        }
        catch (Ungueltig u) { return new Pruefung(null, u.Message); }
        catch (Exception) { return new Pruefung(null, "kein gültiges JSON"); }
    }

    /// <summary>Findet die Bausteinliste: eine A2UI-Nachricht `{"version":"v0.9","updateComponents":{…}}`, eine Folge solcher Nachrichten
    /// (Array, createSurface davor wird übersprungen), updateComponents selbst oder nur `{"components":[…]}`.</summary>
    private static List<object?> BausteineAus(string roh)
    {
        var wert = JSON.Wert(Encoding.UTF8.GetBytes(roh.Trim())) ?? throw new Ungueltig("kein gültiges JSON");
        if (wert is List<object?> folge)
        {
            // Wie in A2UI: Ein späteres updateComponents ersetzt Bausteine gleicher id; innerhalb einer Nachricht bleibt eine doppelte id ein Fehler.
            var alle = new List<(string Schluessel, object? Baustein)>();
            var position = new Dictionary<string, int>();
            var ohneId = 0;
            for (var i = 0; i < folge.Count; i++)
            {
                if (folge[i] is not JSONObjekt nachricht) throw new Ungueltig($"Nachricht {i} ist kein Objekt");
                var teil = KomponentenListe(nachricht);
                if (teil == null) continue;
                var inDieser = new HashSet<string>();
                foreach (var b in teil)
                {
                    var id = (b as JSONObjekt)?.Text("id") ?? "";
                    if (id.Length > 0 && !inDieser.Add(id)) throw new Ungueltig($"id {id} doppelt");
                    var schluessel = id.Length == 0 ? "\0" + ohneId : id;
                    if (id.Length == 0) ohneId++;
                    if (position.TryGetValue(schluessel, out var p)) alle[p] = (schluessel, b);
                    else { position[schluessel] = alle.Count; alle.Add((schluessel, b)); }
                }
            }
            if (alle.Count == 0) throw new Ungueltig("keine Bausteine");
            return alle.Select(x => x.Baustein).ToList();
        }
        if (wert is not JSONObjekt o || KomponentenListe(o) is not { } liste) throw new Ungueltig("keine Bausteine");
        return liste;
    }

    private static List<object?>? KomponentenListe(JSONObjekt o)
    {
        if (o.Text("version") is { Length: > 0 } v && !v.StartsWith("v0.9", StringComparison.Ordinal) && !v.StartsWith("v1", StringComparison.Ordinal))
            throw new Ungueltig($"Protokoll {v} nicht unterstützt");
        if (o.ContainsKey("deleteSurface") || o.ContainsKey("updateDataModel")) throw new Ungueltig("Datenmodell und Flächenwechsel nicht unterstützt");
        var update = o.Obj("updateComponents") ?? o;
        return update.Liste("components");
    }

    /// <summary>Nur echte Zahlen zählen (keine Wahrheitswerte).</summary>
    private static double? ZahlWert(object? v) => v switch { long l => l, int i => i, double d => d, _ => null };

    /// <summary>Zahlen immer kulturunabhängig: Auf einem deutschen Windows würde aus „26.5“ sonst 265.</summary>
    private static string? AlsText(object? v) => v switch
    {
        string s => s,
        bool b => b ? "true" : "false",
        long l => l.ToString(CultureInfo.InvariantCulture),
        int i => i.ToString(CultureInfo.InvariantCulture),
        double d => d == Math.Round(d) && Math.Abs(d) < 1e15 ? ((long)d).ToString(CultureInfo.InvariantCulture) : d.ToString("R", CultureInfo.InvariantCulture),
        _ => null,
    };

    private static double? ZahlAusText(string t)
        => double.TryParse(t, NumberStyles.Float, CultureInfo.InvariantCulture, out var d) ? d : null;

    /// <summary>Baut den Baum ab „root“ (sonst dem ersten Baustein), prüft dabei jede Eigenschaft und alle Grenzen.</summary>
    private sealed class Leser
    {
        private readonly Dictionary<string, JSONObjekt> nachId = new();
        private readonly List<string> reihenfolge = new();
        private int gebaut;
        private int zeichen;
        private readonly Func<string, bool>? adresseErlaubt;
        private readonly bool teilweise;
        /// <summary>Einzelne fehlerhafte Inhaltsbausteine fallen heraus statt des ganzen Layouts; der Grund steht hier fürs Logbuch.</summary>
        public List<string> Ausgelassen { get; } = new();

        public Leser(List<object?> liste, Func<string, bool>? adresseErlaubt, bool teilweise = false)
        {
            this.adresseErlaubt = adresseErlaubt;
            this.teilweise = teilweise;
            if (liste.Count > MaxBausteine) throw new Ungueltig($"mehr als {MaxBausteine} Bausteine");
            for (var i = 0; i < liste.Count; i++)
            {
                if (liste[i] is not JSONObjekt b) throw new Ungueltig($"Baustein {i} ist kein Objekt");
                if (b.Text("id") is not { Length: > 0 } id) throw new Ungueltig($"Baustein {i} ohne id");
                if (nachId.ContainsKey(id)) throw new Ungueltig($"id {id} doppelt");
                nachId[id] = b;
                reihenfolge.Add(id);
            }
        }

        public Knoten Wurzel()
        {
            if (teilweise && !nachId.ContainsKey("root")) throw new Ungueltig("root fehlt noch");
            var start = nachId.ContainsKey("root") ? "root" : reihenfolge.FirstOrDefault() ?? throw new Ungueltig("keine Bausteine");
            var pfad = new HashSet<string>();
            return Baustein(start, 0, pfad)
                ?? throw new Ungueltig(Ausgelassen.Count == 0 ? "nach dem Aussortieren nicht freigegebener Adressen leer" : "leer: " + string.Join("; ", Ausgelassen).Schnitt(300));
        }

        /// <summary>null = Baustein fällt heraus (Bild oder Quelle mit nicht freigegebener Adresse, danach leerer Container).</summary>
        private Knoten? Baustein(string id, int tiefe, HashSet<string> pfad)
        {
            if (tiefe > MaxTiefe) throw new Ungueltig("zu tief verschachtelt", ganz: true);
            if (!pfad.Add(id)) throw new Ungueltig($"Zyklus bei {id}", ganz: true);
            try
            {
                gebaut++;
                if (gebaut > MaxBausteine) throw new Ungueltig("zu viele Bausteine", ganz: true);
                if (!nachId.TryGetValue(id, out var b)) return teilweise ? new Knoten.Platzhalter() : Weg(id, "Baustein fehlt");
                // Inhaltsfehler (unbekannter Typ, Aktion, kaputte Werte) kosten nur diesen Baustein; Grenzen und Zyklen das ganze Layout.
                try { return Inhalt(b, tiefe, pfad); }
                catch (Ungueltig u) when (!u.Ganz) { return Weg(id, u.Message); }
            }
            finally { pfad.Remove(id); }
        }

        private Knoten? Weg(string id, string grund)
        {
            if (Ausgelassen.Count < 20) Ausgelassen.Add($"{id}: {grund}");
            return null;
        }

        private static string S(JSONObjekt b, string k) => b.Text(k) ?? "";

        private Knoten? Inhalt(JSONObjekt roh, int tiefe, HashSet<string> pfad)
        {
            var b = new JSONObjekt(roh);
            var art = Art(b);
            if (!Erlaubt.Contains(art)) throw new Ungueltig($"Baustein {art} nicht erlaubt");
            // Keine Aktionen, keine Bindung an Daten oder Funktionen: reine Anzeige.
            if (new[] { "action", "actions", "onClick", "checks" }.Any(b.ContainsKey)) throw new Ungueltig("Aktionen nicht erlaubt");
            switch (art)
            {
                case "Text": return new Knoten.Text(Text(b, "text", pflicht: true), TextArtAus(S(b, "variant")));
                case "Image":
                    {
                        var u = Url(b, "url");
                        if (!Frei(u)) return null;
                        var beschreibung = Text(b, "description");
                        return new Knoten.Bild(u, beschreibung.Length == 0 ? Text(b, "alt") : beschreibung, BildArtAus(S(b, "variant")));
                    }
                case "Row": return Kinder(b, tiefe, pfad) is { } z ? new Knoten.Zeile(z) : null;
                case "Column": return Kinder(b, tiefe, pfad) is { } s ? new Knoten.Spalte(s) : null;
                case "List": return Kinder(b, tiefe, pfad) is { } l ? new Knoten.Liste(l, S(b, "direction") == "horizontal") : null;
                case "Card":
                    {
                        var kind = S(b, "child");
                        if (kind.Length == 0) throw new Ungueltig("Card ohne child");
                        return Baustein(kind, tiefe + 1, pfad) is { } k ? new Knoten.Karte(k, KartenTon(S(b, "tone"))) : null;
                    }
                case "Divider": return new Knoten.Trenner();
                case "Table": return Tabelle(b);
                case "Chart": return Diagramm(b);
                case "Metric":
                    {
                        Trend? trend = S(b, "trend").ToLowerInvariant() switch
                        {
                            "up" or "rising" or "hoch" => Trend.Hoch,
                            "down" or "falling" or "runter" => Trend.Runter,
                            "flat" or "stable" or "gleich" => Trend.Gleich,
                            _ => null,
                        };
                        return new Knoten.Kennzahl(Text(b, "value", pflicht: true), Text(b, "label"), Text(b, "caption"), trend,
                            S(b, "tone").Length == 0 ? null : TonAus(S(b, "tone")));
                    }
                case "Progress": return Fortschritt(b);
                case "Badge": return new Knoten.Plakette(Text(b, "text", pflicht: true).Schnitt(40), TonAus(S(b, "tone")));
                case "KeyValue": return Merkmale(b);
                case "Callout":
                    {
                        var t = TonAus(S(b, "tone"));
                        return new Knoten.Hinweis(Text(b, "text", pflicht: true), t == Ton.Neutral ? Ton.Info : t);
                    }
                case "Source":
                    {
                        var u = Url(b, "url");
                        if (!Frei(u)) return null;
                        var titel = Text(b, "title");
                        return new Knoten.Quelle(titel.Length == 0 ? u : titel, u);
                    }
                default: throw new Ungueltig($"Baustein {art} nicht erlaubt");
            }
        }

        private static double? Zahl(JSONObjekt b, string feld)
        {
            double? d;
            if (ZahlWert(b.GetValueOrDefault(feld)) is { } n) d = n;
            else if (b.Text(feld) is { } t)
            {
                var x = t.Replace(",", ".").Trim();
                if (x.EndsWith('%')) x = x[..^1];
                d = ZahlAusText(x.Trim());
            }
            else d = null;
            return d is { } w && double.IsFinite(w) ? w : null;
        }

        private Knoten Fortschritt(JSONObjekt b)
        {
            var wert = Zahl(b, "value") ?? throw new Ungueltig("Progress: value keine Zahl");
            var max = Zahl(b, "max") ?? 100;
            if (max <= 0) throw new Ungueltig("Progress: max nicht positiv");
            return new Knoten.Fortschritt(Text(b, "label"), wert, max, Text(b, "caption"),
                S(b, "tone").Length == 0 ? null : TonAus(S(b, "tone")), S(b, "variant") == "ring");
        }

        /// <summary>A2UI v0.9 schreibt den Typ als Zeichenkette in „component“; ältere Entwürfe als einziges Schlüsselobjekt.</summary>
        private static string Art(JSONObjekt b)
        {
            b.TryGetValue("component", out var c);
            if (c is string s) return s;
            if (c is JSONObjekt o)
            {
                if (o.Count != 1) throw new Ungueltig("Bausteintyp unklar");
                var (name, inhalt) = o.First();
                if (inhalt is JSONObjekt p) foreach (var (k, v) in p) if (!b.ContainsKey(k)) b[k] = v;
                return name;
            }
            throw new Ungueltig("Baustein ohne Typ");
        }

        private bool Frei(string url) => adresseErlaubt?.Invoke(url) ?? true;

        private List<Knoten>? Kinder(JSONObjekt b, int tiefe, HashSet<string> pfad)
        {
            List<string> ids;
            b.TryGetValue("children", out var c);
            switch (c)
            {
                case List<object?> l:
                    ids = l.Select(x => x as string ?? throw new Ungueltig("Kind ist keine id")).ToList();
                    break;
                // A2UI-Form {"explicitList": [...]}; Vorlagen mit Datenbindung („template“) gibt es hier nicht.
                case JSONObjekt o:
                    ids = (o.Liste("explicitList") ?? throw new Ungueltig("Kinder-Vorlagen nicht unterstützt")).Select(x => x as string ?? "").ToList();
                    break;
                case null: ids = new List<string>(); break;
                default: throw new Ungueltig("children unklar");
            }
            if (ids.Count > MaxKinder) throw new Ungueltig("zu viele Kinder");
            if (ids.Count == 0) throw new Ungueltig("leerer Container");
            var liste = new List<Knoten>();
            foreach (var id in ids) if (Baustein(id, tiefe + 1, pfad) is { } k) liste.Add(k);
            return liste.Count == 0 ? null : liste;
        }

        /// <summary>Nur wörtliche Texte: eine Zeichenkette oder {"literalString": …}; Pfade ins Datenmodell gibt es nicht.</summary>
        private string Text(JSONObjekt b, string feld, bool pflicht = false)
        {
            string roh;
            b.TryGetValue(feld, out var v);
            switch (v)
            {
                case null:
                    if (pflicht) throw new Ungueltig($"{feld} fehlt");
                    return "";
                case JSONObjekt o:
                    if (!o.TryGetValue("literalString", out var l)) throw new Ungueltig($"{feld} ist keine feste Zeichenkette");
                    roh = AlsText(l) ?? "";
                    break;
                default:
                    roh = AlsText(v) ?? throw new Ungueltig($"{feld} unklar");
                    break;
            }
            var t = roh.Trim();
            if (pflicht && t.Length == 0) throw new Ungueltig($"{feld} leer");
            if (t.Length > MaxText) throw new Ungueltig($"{feld} zu lang");
            zeichen += t.Length;
            if (zeichen > MaxZeichenGesamt) throw new Ungueltig("zu viel Text", ganz: true);
            return t;
        }

        /// <summary>Nur https-Adressen ohne Zugangsdaten: Bilder und Quellen kommen aus dem Netz, nie aus Dateien des PCs.</summary>
        private string Url(JSONObjekt b, string feld)
        {
            var u = Text(b, feld, pflicht: true);
            if (u.Length > MaxUrl) throw new Ungueltig("Adresse zu lang");
            if (!Uri.TryCreate(u, UriKind.Absolute, out var k)) throw new Ungueltig("Adresse ungültig");
            if (!string.Equals(k.Scheme, "https", StringComparison.OrdinalIgnoreCase) || k.Host.Length == 0 || k.UserInfo.Length > 0) throw new Ungueltig("nur https-Adressen");
            if (!Oeffentlich(k.Host)) throw new Ungueltig("nur öffentliche Hosts");
            return u;
        }

        private List<string> Zellen(List<object?>? a, int max, string was)
        {
            if (a == null) throw new Ungueltig($"{was} fehlt");
            if (a.Count > max) throw new Ungueltig($"{was} zu viele");
            return a.Select(v =>
            {
                var t = v == null ? "" : (AlsText(v) ?? throw new Ungueltig($"{was}: Zelle unklar")).Trim();
                if (t.Length > MaxText) throw new Ungueltig($"{was}: Zelle zu lang");
                zeichen += t.Length;
                if (zeichen > MaxZeichenGesamt) throw new Ungueltig("zu viel Text", ganz: true);
                return t;
            }).ToList();
        }

        private Knoten Tabelle(JSONObjekt b)
        {
            var spalten = Zellen(b.Liste("columns"), MaxSpalten, "columns");
            if (spalten.Count == 0) throw new Ungueltig("Tabelle ohne Spalten");
            var rows = b.Liste("rows") ?? throw new Ungueltig("Tabelle ohne rows");
            if (rows.Count == 0 || rows.Count > MaxZeilen) throw new Ungueltig("Tabelle: Zeilenzahl");
            var zeilen = rows.Select((r, i) =>
            {
                var z = Zellen(r as List<object?>, MaxSpalten, $"Zeile {i}");
                while (z.Count < spalten.Count) z.Add("");
                return (IReadOnlyList<string>)z.Take(spalten.Count).ToList();
            }).ToList();
            return new Knoten.Tabelle(spalten, zeilen);
        }

        private Knoten Diagramm(JSONObjekt b)
        {
            var art = (b.Text("chartType") ?? "bar") switch
            {
                "bar" or "" => DiagrammArt.Balken,
                "line" => DiagrammArt.Linie,
                "pie" => DiagrammArt.Kreis,
                "donut" => DiagrammArt.Ring,
                _ => throw new Ungueltig("Diagrammart nicht unterstützt"),
            };
            var kreis = art is DiagrammArt.Kreis or DiagrammArt.Ring;
            var beschriftungen = Zellen(b.Liste("labels"), MaxPunkte, "labels");
            if (beschriftungen.Count == 0) throw new Ungueltig("Diagramm ohne labels");
            var series = b.Liste("series") ?? throw new Ungueltig("Diagramm ohne series");
            if (series.Count == 0 || series.Count > MaxReihen) throw new Ungueltig("Diagramm: Reihenzahl");
            if (kreis && series.Count != 1) throw new Ungueltig("Kreisdiagramm: genau eine Reihe");
            var reihen = series.Select((e, i) =>
            {
                if (e is not JSONObjekt s) throw new Ungueltig($"Reihe {i} unklar");
                var w = s.Liste("values") ?? throw new Ungueltig($"Reihe {i} ohne values");
                if (w.Count != beschriftungen.Count) throw new Ungueltig($"Reihe {i}: Anzahl passt nicht zu labels");
                var werte = w.Select((v, k) =>
                {
                    var d = ZahlWert(v) ?? (v is string t ? ZahlAusText(t.Replace(",", ".")) : null) ?? throw new Ungueltig($"Reihe {i}: Wert {k} keine Zahl");
                    if (!double.IsFinite(d)) throw new Ungueltig($"Reihe {i}: Wert {k} nicht endlich");
                    return d;
                }).ToList();
                return new Reihe(Text(s, "name"), werte);
            }).ToList();
            if (kreis && (reihen[0].Werte.Any(x => x < 0) || reihen[0].Werte.Sum() <= 0)) throw new Ungueltig("Kreisdiagramm: nur positive Anteile");
            return new Knoten.Diagramm(art, Text(b, "title"), beschriftungen, reihen, Text(b, "unit"));
        }

        private Knoten Merkmale(JSONObjekt b)
        {
            var items = b.Liste("items") ?? throw new Ungueltig("KeyValue ohne items");
            if (items.Count == 0 || items.Count > MaxZeilen) throw new Ungueltig("KeyValue: Anzahl");
            return new Knoten.Merkmale(items.Select((e, i) =>
            {
                if (e is not JSONObjekt o) throw new Ungueltig($"KeyValue {i} unklar");
                return (Text(o, "label", pflicht: true), Text(o, "value", pflicht: true));
            }).ToList());
        }

        private static TextArt TextArtAus(string v) => v.ToLowerInvariant() switch
        {
            "h1" => TextArt.H1, "h2" => TextArt.H2, "h3" => TextArt.H3, "h4" => TextArt.H4, "h5" => TextArt.H5, "caption" => TextArt.Caption, _ => TextArt.Body,
        };

        private static BildArt BildArtAus(string v) => v switch
        {
            "icon" => BildArt.Icon, "avatar" => BildArt.Avatar, "smallFeature" => BildArt.Klein, "largeFeature" => BildArt.Gross, "header" => BildArt.Kopf, _ => BildArt.Mittel,
        };
    }

    /// <summary>Ton einer Karte: leer, „neutral“ oder unbekannt = die neutrale Glaskarte (null), sonst farbig.</summary>
    public static Ton? KartenTon(string v) { var t = TonAus(v); return t == Ton.Neutral ? null : t; }

    /// <summary>`ton(_:)` der Mac-Fassung; eigener Name, weil der Typ schon Ton heißt.</summary>
    public static Ton TonAus(string v) => v.ToLowerInvariant() switch
    {
        "positive" or "success" or "good" or "gut" => Ton.Positiv,
        "warning" or "caution" => Ton.Warnung,
        "negative" or "danger" or "error" or "bad" or "critical" => Ton.Negativ,
        "accent" or "primary" or "highlight" or "brand" => Ton.Akzent,
        "info" => Ton.Info,
        _ => Ton.Neutral,
    };

    /// <summary>Keine IP-Adressen und keine Namen aus Heim-, VPN- oder lokalen Netzen: Bilder lädt die App von selbst.</summary>
    public static bool Oeffentlich(string host)
    {
        var h = host.ToLowerInvariant().TrimEnd('.');
        if (h.StartsWith('[')) h = h[1..];
        if (h.EndsWith(']')) h = h[..^1];
        if (!h.Contains('.') || h.Contains(':')) return false;
        if (h.All(c => char.IsDigit(c) || c == '.')) return false;
        var lokal = new[] { ".local", ".lan", ".home", ".internal", ".localhost", ".intranet", ".fritz.box", ".home.arpa" };
        return !lokal.Any(h.EndsWith) && !new[] { "localhost", "fritz.box", "speedport.ip", "tendawifi.com" }.Contains(h);
    }

    /// <summary>Steht die Adresse vollständig im Text (auch JSON-maskiert mit \/)? Ein abgeschnittener Anfang einer längeren Adresse
    /// zählt nicht: Nach dem Treffer darf kein weiteres Adresszeichen folgen.</summary>
    public static bool AdresseSteht(string url, string text)
    {
        if (url.Length == 0) return false;
        foreach (var form in new[] { url, url.Replace("/", "\\/") })
        {
            for (var i = text.IndexOf(form, StringComparison.Ordinal); i >= 0; i = text.IndexOf(form, i + 1, StringComparison.Ordinal))
            {
                var ende = i + form.Length;
                if (ende >= text.Length || char.IsWhiteSpace(text[ende]) || "\"'<>()[]{}\\,`|".Contains(text[ende])) return true;
                // Satzzeichen am Satzende („… https://a/b.“) gehören nicht zur Adresse.
                if (".;:!?".Contains(text[ende]) && (ende + 1 >= text.Length || char.IsWhiteSpace(text[ende + 1]) || "\"')]}".Contains(text[ende + 1]))) return true;
            }
        }
        return false;
    }

    /// <summary>Schreibt einen geprüften Baum als kanonische A2UI-v0.9-Nachrichtenfolge (createSurface + updateComponents) mit frischen ids.
    /// Gespeichert wird nur diese Form: Sie enthält nur Freigegebenes.</summary>
    public static string Kanonisch(Knoten wurzel)
    {
        var liste = new List<JSONObjekt>();
        var n = 0;
        string Neu(Knoten k, string? vorgabe = null)
        {
            var id = vorgabe ?? "b" + n;
            if (vorgabe == null) n++;
            var o = new JSONObjekt { ["id"] = id };
            List<string> Kinder(IEnumerable<Knoten> l) => l.Select(x => Neu(x)).ToList();
            switch (k)
            {
                case Knoten.Text t: o["component"] = "Text"; o["text"] = t.Inhalt; o["variant"] = Roh(t.Art); break;
                case Knoten.Bild b:
                    o["component"] = "Image"; o["url"] = b.Url; o["description"] = b.Beschreibung;
                    o["variant"] = b.Art switch
                    {
                        BildArt.Icon => "icon", BildArt.Avatar => "avatar", BildArt.Klein => "smallFeature", BildArt.Gross => "largeFeature", BildArt.Kopf => "header", _ => "mediumFeature",
                    };
                    break;
                case Knoten.Zeile z: o["component"] = "Row"; o["children"] = Kinder(z.Kinder); break;
                case Knoten.Spalte s: o["component"] = "Column"; o["children"] = Kinder(s.Kinder); break;
                case Knoten.Liste l: o["component"] = "List"; o["children"] = Kinder(l.Kinder); o["direction"] = l.Waagerecht ? "horizontal" : "vertical"; break;
                case Knoten.Karte c: o["component"] = "Card"; o["child"] = Neu(c.Kind); if (c.Ton is { } ct) o["tone"] = Roh(ct); break;
                case Knoten.Trenner or Knoten.Platzhalter: o["component"] = "Divider"; break;
                case Knoten.Tabelle tb: o["component"] = "Table"; o["columns"] = tb.Spalten.ToList(); o["rows"] = tb.Zeilen.Select(r => r.ToList()).ToList(); break;
                case Knoten.Diagramm d:
                    o["component"] = "Chart"; o["chartType"] = Roh(d.Art); o["title"] = d.Titel; o["labels"] = d.Beschriftungen.ToList(); o["unit"] = d.Einheit;
                    o["series"] = d.Reihen.Select(r => new JSONObjekt { ["name"] = r.Name, ["values"] = r.Werte.ToList() }).ToList();
                    break;
                case Knoten.Kennzahl m:
                    o["component"] = "Metric"; o["value"] = m.Wert; o["label"] = m.Bezeichnung; o["caption"] = m.Zusatz;
                    if (m.Trend is { } tr) o["trend"] = Roh(tr);
                    if (m.Ton is { } mt) o["tone"] = Roh(mt);
                    break;
                case Knoten.Fortschritt f:
                    o["component"] = "Progress"; o["label"] = f.Bezeichnung; o["value"] = f.Wert; o["max"] = f.Max; o["caption"] = f.Zusatz; o["variant"] = f.Ring ? "ring" : "bar";
                    if (f.Ton is { } ft) o["tone"] = Roh(ft);
                    break;
                case Knoten.Plakette p: o["component"] = "Badge"; o["text"] = p.Inhalt; o["tone"] = Roh(p.Ton); break;
                case Knoten.Merkmale mm: o["component"] = "KeyValue"; o["items"] = mm.Eintraege.Select(e => new JSONObjekt { ["label"] = e.Bezeichnung, ["value"] = e.Wert }).ToList(); break;
                case Knoten.Hinweis h: o["component"] = "Callout"; o["text"] = h.Inhalt; o["tone"] = Roh(h.Ton); break;
                case Knoten.Quelle q: o["component"] = "Source"; o["title"] = q.Titel; o["url"] = q.Url; break;
            }
            liste.Add(o);
            return id;
        }
        Neu(wurzel, "root");
        var folge = new List<JSONObjekt>
        {
            new() { ["version"] = Protokoll, ["createSurface"] = new JSONObjekt { ["surfaceId"] = Flaeche, ["catalogId"] = Katalog } },
            new() { ["version"] = Protokoll, ["updateComponents"] = new JSONObjekt { ["surfaceId"] = Flaeche, ["components"] = liste } },
        };
        try { return JSON.Text(folge); } catch { return ""; }
    }

    /// <summary>Auftrag an den Gestalter (eigener Modellschritt, früh parallel zur Antwort oder nach ihr, getippt wie gesprochen): Die Antwort
    /// selbst, ihre Sprachausgabe und das Hauptmodell bleiben dadurch genau wie im klassischen Design; das Layout kommt dazu.</summary>
    public static readonly string Gestalter = """
    Du bist der UI-Gestalter von Jarvis (Franks Assistent-App, hier {{NAME}} auf seinem {{RECHNER}}). Du bekommst Franks Frage, das Material (Werkzeug-Ergebnisse) und Jarvis' Textantwort; schreibt Jarvis sie noch parallel aus demselben Material, fehlt sie: Dann gestalte aus Frage und Material, der Text steht als Volltext unter deiner Oberfläche; zeige in diesem Fall nur Daten und Fakten aus dem Material (Kennzahlen, Verläufe, Vergleiche, Tabellen, Anteile), keine eigenen Bewertungen, Empfehlungen, Plaketten mit Urteil oder Callouts, und Töne nur nach Zielwerten, die im Material stehen. Baue daraus eine echte, visuell starke Oberfläche nach Google A2UI v0.9, die den Inhalt auf einen Blick erfassbar macht, ähnlich einem modernen Dashboard: eigenständige Karten mit farbigen Hintergründen, große Kennzahlen, Fortschrittsbalken und -ringe, Kreis- und Ringdiagramme für Anteile, Verlaufskurven, Balken für Vergleiche, Tabellen, Bilder, Plaketten und Hinweise. Kein Fließtext-Abklatsch: Wandle Zahlen, Listen, Vergleiche und Bewertungen in passende Bausteine; Fließtext nur kurz als Einordnung (body, höchstens zwei Sätze je Karte).

    Antworte mit GENAU einem JSON-Objekt und sonst nichts:
    {"components": [ … ]}
    Nur wenn die Antwort lediglich eine kurze Bestätigung, Rückfrage oder ein einzelner Satz ohne Struktur ist: {"keine": true}

    components ist eine flache Liste; jeder Baustein hat "id" und "component"; der mit id "root" ist die Wurzel (meist eine Column); Kinder nennst du per id. Die Oberfläche wird schon gezeichnet, während du schreibst: root ZUERST, danach jeden Baustein direkt nach seinem Eltern-Baustein in Lesereihenfolge von oben nach unten (Tiefensuche, Geschwister in Anzeigereihenfolge), die wichtigste Aussage und Kennzahlen zuerst. Erlaubt sind nur:
    - Text: "text", "variant" (h2, h3, h4, body, caption)
    - Column / Row: "children" [ids]. Row = nebeneinander (in schmalen Fenstern wischbar), ideal für 2–4 Kennzahl-Karten oder Vergleichskarten.
    - List: "children" [ids], "direction" ("vertical" oder "horizontal")
    - Card: "child" (eine id, meist eine Column), "tone" (accent, positive, warning, negative, info, neutral) = farbiger Hintergrund. Nutze Töne bewusst: gut/im Ziel positive, auffällig warning, schlecht negative, Überschrift/Hauptaussage accent.
    - Divider
    - Metric: "value" (groß, mit Einheit, z. B. "26 ms"), "label", "caption" (Vergleich, z. B. "Ø 33 ms"), "trend" (up, down, flat), "tone"
    - Progress: "label", "value" (Zahl), "max" (Zahl, Vorgabe 100), "caption", "tone", "variant" ("bar" oder "ring") = Zielerreichung, Erholung, Score, Anteil vom Ziel
    - Chart: "chartType" ("bar", "line", "pie", "donut"), "title", "labels" [Texte], "series" [{"name", "values" [Zahlen, so viele wie labels]}], "unit". line = Verlauf über Zeit; bar = Vergleich; pie/donut = Anteile eines Ganzen (genau eine Reihe, nur positive Werte).
    - Table: "columns" [Texte], "rows" [[Texte]] (höchstens 12 Spalten, 80 Zeilen)
    - KeyValue: "items" [{"label", "value"}]
    - Badge: "text" (1–3 Wörter), "tone"
    - Callout: "text", "tone" (info, positive, warning, negative) = Empfehlung oder Warnung
    - Image: "url" (nur https-Adressen, die wörtlich im Material stehen; nie erfinden), "description", "variant" (smallFeature, mediumFeature, largeFeature)
    - Source: "title", "url" (nur echte Quellen aus dem Material)
    Regeln: Zahlen und Fakten NUR aus Antwort (falls vorhanden) und Material, nichts erfinden, nichts weglassen, was Frank wissen muss. Keine Knöpfe, keine Aktionen, keine Datenbindung, kein Markdown. Höchstens 120 Bausteine. Deutsche Texte, kurze Beschriftungen.
    Aufbau-Vorbild Gesundheits-Dashboard: root Column → Card(accent) mit h2-Titel und caption; Row aus 3 Card mit je Metric (HRV, Ruhepuls, VO2max, Ton nach Ziel); Card mit Progress-Ringen (Erholung, Schlafziel); Card mit Chart line (Verlauf); Card mit Chart donut (Schlafphasen); Callout mit Empfehlung.
    Aufbau-Vorbild Vergleich: root Column → h2 → Row aus je einer Card pro Kandidat (Image, h3, Metric Preis, KeyValue, Badge) → Chart bar mit der wichtigsten Vergleichsgröße → Callout mit Empfehlung.
    """.Replace("{{NAME}}", AppInfo.Name).Replace("{{RECHNER}}", AppInfo.Rechner);

    /// <summary>Beispiel für die Vorschau im Reiter UI: ein Gesundheits-Dashboard aus Beispieldaten, so wie der Gestalter es baut.</summary>
    public const string BeispielGesundheit = """
    {"components":[
    {"id":"root","component":"Column","children":["kopf","reihe","ziele","verlauf","schlaf","rat"]},
    {"id":"kopf","component":"Card","tone":"accent","child":"kopfS"},
    {"id":"kopfS","component":"Column","children":["kopfT","kopfU","kopfB"]},
    {"id":"kopfT","component":"Text","text":"Dein Gesundheits-Check","variant":"h2"},
    {"id":"kopfU","component":"Text","text":"Beispieldaten · Donnerstag","variant":"caption"},
    {"id":"kopfB","component":"Row","children":["b1","b2"]},
    {"id":"b1","component":"Badge","text":"Erholung niedrig","tone":"warning"},
    {"id":"b2","component":"Badge","text":"Schlafziel erreicht","tone":"positive"},
    {"id":"reihe","component":"Row","children":["c1","c2","c3"]},
    {"id":"c1","component":"Card","tone":"negative","child":"m1"},
    {"id":"m1","component":"Metric","value":"26 ms","label":"HRV","caption":"Ø 33 ms","trend":"down","tone":"negative"},
    {"id":"c2","component":"Card","tone":"warning","child":"m2"},
    {"id":"m2","component":"Metric","value":"66","label":"Ruhepuls","caption":"Ø 60 Schläge","trend":"up","tone":"warning"},
    {"id":"c3","component":"Card","tone":"positive","child":"m3"},
    {"id":"m3","component":"Metric","value":"44","label":"VO2max","caption":"Ø 42","trend":"up","tone":"positive"},
    {"id":"ziele","component":"Card","child":"zS"},
    {"id":"zS","component":"Column","children":["zT","zR","zB"]},
    {"id":"zT","component":"Text","text":"Ziele heute","variant":"h3"},
    {"id":"zR","component":"Row","children":["p1","p2"]},
    {"id":"p1","component":"Progress","label":"Erholung","value":44,"max":100,"caption":"Ø 61 %","tone":"warning","variant":"ring"},
    {"id":"p2","component":"Progress","label":"Schlaf","value":10.8,"max":9,"caption":"10,8 von 9 Std.","tone":"positive","variant":"ring"},
    {"id":"zB","component":"Progress","label":"Tiefschlafanteil","value":16,"max":19,"caption":"16 % statt üblich 19 %","tone":"warning","variant":"bar"},
    {"id":"verlauf","component":"Card","child":"vS"},
    {"id":"vS","component":"Column","children":["vC"]},
    {"id":"vC","component":"Chart","chartType":"line","title":"HRV der Woche","labels":["Fr","Sa","So","Mo","Di","Mi","Do"],"series":[{"name":"HRV","values":[35,34,31,29,30,27,26]}],"unit":"ms"},
    {"id":"schlaf","component":"Card","child":"sS"},
    {"id":"sS","component":"Column","children":["sC"]},
    {"id":"sC","component":"Chart","chartType":"donut","title":"Schlafphasen","labels":["Tiefschlaf","Traumschlaf","Leichtschlaf","Wach"],"series":[{"name":"Minuten","values":[101,155,352,40]}],"unit":"min"},
    {"id":"rat","component":"Callout","text":"Heute locker bleiben: Spaziergang statt Intervalle, abends Atemübung und früh ins Bett.","tone":"info"}
    ]}
    """;

    /// <summary>Dieselben Beispieldaten im klassischen Design (Text mit leichtem Markdown), für den Vergleich in der Vorschau.</summary>
    public const string BeispielText = "### Dein Gesundheits-Check\n\n- ❤️ **HRV 26 ms** (Ø 33 ms), gesunken\n- 💓 **Ruhepuls 66** (Ø 60), gestiegen\n- 🏃 **VO2max 44** (Ø 42)\n- 💤 **Schlaf 10,8 Std.**, Tiefschlafanteil 16 %\n- ⚠️ **Erholung 44 %** (Ø 61 %)\n\nHeute locker bleiben: Spaziergang statt Intervalle, abends Atemübung und früh ins Bett.";
}
