using System.Globalization;
using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>
/// Löschen per Sprache nur nach Franks ausdrücklichem Ja (Franks Regel vom 19.12.2026, Schutz vor Hörfehlern; wie am Handy ab 1.8.1120/1.8.1121,
/// `Jarvis/app/src/main/java/de/frank/jarvis/faehigkeit/LoeschSchutz.kt`, und am Mac ab 1.0.109). Sitzt nur dort, wo das Modell Werkzeuge aufruft
/// (`JarvisAgent.FuehreAus`); die Bedienung am Bildschirm ruft Ablage, Prompts, Erinnerungen und Handy-Werkzeuge direkt auf und bleibt unberührt.
///
/// - Was dieser Rechner selbst ausführt (Ablage, Prompts und Erinnerungen über den AblageAbgleich, eigene Windows-Werkzeuge), erreicht den Schutz des
///   Handys nie. Dafür gilt hier derselbe Ablauf wie im Gespräch am Handy: Der erste löschende Aufruf führt nie aus und liefert „RÜCKFRAGE NÖTIG“;
///   Franks nächste Nachricht mit ausdrücklichem Ja bestätigt den erneuten Aufruf mit denselben Angaben, ein Nein oder Unklares verwirft ihn.
///   Ein Retry mit verbrauchtem Code löscht nie doppelt.
/// - Handy-Werkzeuge prüft das Handy selbst (Rückfrage mit Code). Den Code lässt der Rechner zusätzlich erst in einer späteren Nachricht von Frank und
///   nur nach seinem Ja durch: Das Handy misst beim Plugin nur den Abstand, die Werkzeugschleife hier könnte sich sonst im selben Zug bestätigen.
/// - Kanal- und Helferläufe (`AgentenKanal.ImLauf`) und Läufe ohne Nachricht von Frank löschen nie.
/// </summary>
public static class LoeschSchutz
{
    /// <summary>Das Feld, mit dem das Modell den Code der Rückfrage zurückgibt (wie am Handy).</summary>
    public const string Feld = "loeschen_bestaetigt";
    /// <summary>Am Handy die eigene Bestätigung nach Franks Ja; das Modell setzt es nie, der Rechner entfernt es.</summary>
    private const string FrankHatBestaetigt = "_frank_hat_loeschen_bestaetigt";

    private static readonly TimeSpan Gueltig = TimeSpan.FromMinutes(10);
    private static readonly Regex WortMuster = new("(^|_)(loeschen|entfernen|leeren|verwerfen|vergessen|verdichten)(_|$)", RegexOptions.Compiled);
    private static readonly Regex NameMuster = new("(^|_)(loeschen|vergessen|entfernen|verdichten)(_|$)", RegexOptions.Compiled);
    private static readonly HashSet<string> Nein = new() { "", "nein", "false", "0", "aus", "keine", "nichts" };
    /// <summary>Ein Auswahlwert ohne Schema-Angabe zählt in diesen Feldern im Zweifel auch (wie am Handy).</summary>
    private static readonly HashSet<string> Aktionsfelder = new() { "aktion", "was", "art", "modus", "befehl" };
    /// <summary>Werkzeuge mit eigener Regel statt der allgemeinen Erkennung: `windows_dialog` „vergessen“ verwirft nur eine Dialog-Vormerkung (keine
    /// Daten), Suno fragt selbst nach (Kosten und Löschen, Ja in Franks direkt nächster Nachricht).</summary>
    private static readonly HashSet<string> EigeneRegel = new() { "windows_dialog", "suno_ausfuehren" };

    /// <summary>Halt != null: nichts ausführen, stattdessen dieses Ergebnis ans Modell. Sonst mit Args ausführen; Code = bestätigte Löschung am
    /// Rechner, ihr Ergebnis meldet <see cref="NachErgebnis"/>.</summary>
    public readonly record struct Entscheidung(JSONObjekt Args, string? Code, WerkzeugErgebnis? Halt);
    private static Entscheidung Frei(JSONObjekt a, string? code = null) => new(a, code, null);
    private static Entscheidung Stopp(string text, bool fehler = false) => new(new JSONObjekt(), null, new WerkzeugErgebnis(text, fehler));

    private sealed record Offen(string Werkzeug, string Schluessel, DateTime Zeit, JarvisAgent.FranksNachricht Nachricht, string? Vorschau);
    private sealed record Verbraucht(string Werkzeug, string Schluessel, DateTime Zeit, JarvisAgent.FranksNachricht Nachricht, string? Ergebnis);
    /// <summary>Rückfrage des Handys (Code) mit Werkzeug und Angaben, damit der Rechner weiß, in welcher Nachricht von Frank sie kam und wofür sie gilt.</summary>
    private sealed record HandyRueckfrage(string Werkzeug, string Schluessel, DateTime Zeit, JarvisAgent.FranksNachricht Nachricht);

    private static readonly object Schloss = new();
    private static readonly Dictionary<string, Offen> offen = new();
    private static readonly Dictionary<string, Verbraucht> verbraucht = new();
    private static readonly Dictionary<string, HandyRueckfrage> handy = new();

    private static T Mit<T>(Func<T> f)
    {
        lock (Schloss)
        {
            var grenze = DateTime.UtcNow - Gueltig;
            foreach (var k in offen.Where(x => x.Value.Zeit < grenze).Select(x => x.Key).ToList()) offen.Remove(k);
            foreach (var k in verbraucht.Where(x => x.Value.Zeit < grenze).Select(x => x.Key).ToList()) verbraucht.Remove(k);
            foreach (var k in handy.Where(x => x.Value.Zeit < grenze).Select(x => x.Key).ToList()) handy.Remove(k);
            return f();
        }
    }

    // MARK: Erkennung

    /// <summary>Löscht dieser Aufruf etwas? Kurze Beschreibung („ablage_loeschen (titel: Einkauf)“) oder null.</summary>
    public static string? Loescht(string werkzeug, JSONObjekt a, JSONObjekt? schema)
    {
        if (EigeneRegel.Contains(werkzeug)) return null;
        return NameMuster.IsMatch(werkzeug) || ArgumenteLoeschen(a, schema) ? Beschreibe(werkzeug, a) : null;
    }

    private static bool ArgumenteLoeschen(JSONObjekt a, JSONObjekt? schema)
    {
        var props = schema?.Obj("properties");
        foreach (var (k, wert) in a)
        {
            if (k == Feld) continue;
            var p = props?.Obj(k);
            if (WortMuster.IsMatch(k) && Echt(wert)) return true;
            switch (wert)
            {
                case string s:
                    if (p != null && p.Texte("enum").Contains(s) && WortMuster.IsMatch(s)) return true;
                    if (p == null && Aktionsfelder.Contains(k) && WortMuster.IsMatch(s)) return true;
                    break;
                case JSONObjekt o:
                    if (ArgumenteLoeschen(o, p)) return true;
                    break;
                case List<object?> l:
                    if (l.OfType<JSONObjekt>().Any(o => ArgumenteLoeschen(o, p?.Obj("items")))) return true;
                    break;
            }
        }
        return false;
    }

    private static bool Echt(object? wert) => wert switch
    {
        null => false,
        bool b => b,
        long l => l != 0,
        int i => i != 0,
        double d => d != 0,
        string s => !Nein.Contains(s.Trim().ToLowerInvariant()),
        JSONObjekt o => o.Count > 0,
        System.Collections.ICollection c => c.Count > 0,
        _ => true,
    };

    private static string Wort(object? v) => v switch
    {
        null => "",
        string s => s,
        List<object?> l => string.Join(", ", l.Select(Wort)),
        JSONObjekt o => JSON.Text(o),
        IFormattable f => f.ToString(null, CultureInfo.InvariantCulture),
        _ => v.ToString() ?? "",
    };

    private static string Beschreibe(string werkzeug, JSONObjekt a)
    {
        var angaben = string.Join("; ", a.Keys.Where(k => k != Feld && !k.StartsWith('_')).OrderBy(k => k, StringComparer.Ordinal)
            .Select(k => (k, t: Wort(a[k]))).Where(x => x.t.Length is > 0 and <= 120).Select(x => $"{x.k}: {x.t}"));
        return werkzeug + (angaben.Length == 0 ? "" : $" ({angaben})");
    }

    /// <summary>Die Angaben ohne Code und ohne eigene Bestätigungen, sortiert: gleich, wenn derselbe Wunsch erneut kommt.</summary>
    private static string Schluessel(JSONObjekt a)
    {
        static string Norm(object? v) => v switch
        {
            null => "null",
            JSONObjekt o => "{" + string.Join(",", o.Keys.Where(k => k is not (Feld or "bestaetigt" or "anzahl") && !k.StartsWith('_') && !k.StartsWith("herkunft_", StringComparison.Ordinal)).OrderBy(k => k, StringComparer.Ordinal)
                .Select(k => $"{k}={Norm(o[k])}")) + "}",
            List<object?> l => "[" + string.Join(",", l.Select(Norm)) + "]",
            string s => s.Trim().ToLowerInvariant(),
            _ => Wort(v),
        };
        return Norm(a);
    }

    private const RegexOptions Antwortregeln = RegexOptions.IgnoreCase | RegexOptions.CultureInvariant | RegexOptions.Compiled;
    /// <summary>Strenger als am Handy: Das Ja steht am Anfang der Antwort (nach Füllwörtern), damit „Was genau ist da drin?“ oder „Bist du sicher?“ nie zählt.</summary>
    private const string Fuell = @"^(?:(?:ähm?|also|na|hm+|bitte|ach|oh|jarvis)[\s,.!–-]+)*";
    private static readonly Regex KlaresJa = new(Fuell + @"(?:ja|jawohl|jep|jup|jo|auf jeden fall)(?!\p{L})", Antwortregeln);
    /// <summary>Kurze Zustimmung ohne „ja“ und der wiederholte Löschbefehl: nur als ganze, kurze Antwort.</summary>
    private static readonly Regex KurzesJa = new(Fuell + @"(?:genau|richtig|korrekt|bestätig\p{L}*|weg damit|mach(?:e)? (?:es|das|ruhig)|okay|ok|klar|sicher|gerne?|passt|einverstanden|lösch(?:e|en)?|(?:(?:das|den|die|es) )?(?:kannst|darfst) du (?:\p{L}+ ){0,3}(?:löschen|machen))(?!\p{L})", Antwortregeln);
    /// <summary>Ein Fragewort macht aus jeder Antwort etwas, das erst geklärt werden muss.</summary>
    private static readonly Regex Frage = new(@"\?|(?<!\p{L})(?:was|wie|warum|wieso|weshalb|wer|wo|wann|welche\p{L}*)(?!\p{L})|" + Fuell + @"(?:bist|ist|sind|hast|hat|kannst|soll|gibt|steht) (?:du|das|es|der|die|da|ich)(?!\p{L})", Antwortregeln);
    /// <summary>Verneinungen, die das Löschen nicht ablehnen („das brauche ich nicht mehr“, „kein Problem“).</summary>
    private static readonly Regex Harmlos = new(@"(?<!\p{L})(?:(?:brauch|benötig)\p{L}*(?: \p{L}+){0,4} nicht(?: mehr)?|nicht mehr(?: \p{L}+){0,2} (?:brauch|benötig|gebraucht|nötig)\p{L}*|nicht mehr|kein(?:e|en)? (?:problem|thema|frage|einwand|einwände|sorge|bedenken))(?!\p{L})", Antwortregeln);
    /// <summary>Jede andere Verneinung („Lösch das nicht“, „sicher nicht“, „passt nicht“) gilt nie als Ja.</summary>
    private static readonly Regex NeinAntwort = new(@"(?<!\p{L})(nein|nee|nö|ne|nicht|kein\p{L}*|keinesfalls|niemals|nie|stopp?|abbrechen|abbruch|warte|halt|behalten|lass (es|das)|vergiss es)(?!\p{L})", Antwortregeln);

    /// <summary>Franks Antwort auf die Rückfrage: true = ausdrücklich ja, false = nein oder verneint, null = unklar.</summary>
    public static bool? Antwort(string? worte)
    {
        var t = (worte ?? "").Trim();
        if (t.Length is 0 or > 200) return null;
        var ja = KlaresJa.IsMatch(t);
        // „Ja, das brauche ich nicht mehr“ ist ein Ja; bleibt nach einem Ja eine echte Verneinung übrig („Ja, aber den anderen nicht“), fragt Jarvis neu.
        if (NeinAntwort.IsMatch(ja ? Harmlos.Replace(t, " ") : t)) return ja ? null : false;
        if (Frage.IsMatch(t)) return null;
        return ja || (KurzesJa.IsMatch(t) && t.Split(' ', StringSplitOptions.RemoveEmptyEntries).Length <= 6) ? true : null;
    }

    /// <summary>Antworten des Schutzes (hier oder am Handy), die nichts ausgeführt haben: zählen nie als erledigt.</summary>
    public static bool IstRueckfrage(string text)
        => new[] { "RÜCKFRAGE NÖTIG", "NOCH NICHT", "NICHTS GELÖSCHT", "NICHTS AUSGEFÜHRT", "NICHT GELÖSCHT", "WIEDERHOLUNG ERKANNT" }
            .Any(k => text.StartsWith(k, StringComparison.Ordinal));

    // MARK: Prüfung

    /// <summary>Eine Rückfrage des Handys, die nicht mehr bestätigt werden darf (Nein, Unklares, nicht die direkt nächste Nachricht): bleibt bis zum
    /// Ablauf gemerkt, damit derselbe Code später nicht doch durchkommt (das Handy selbst nähme ihn noch zehn Minuten an).</summary>
    private static void Verfallen(string code) => Mit(() =>
    {
        if (handy.TryGetValue(code, out var h)) handy[code] = h with { Nachricht = new JarvisAgent.FranksNachricht(h.Nachricht.Gespraech, -1_000_000) };
        return 0;
    });

    private const string Hintergrund = "NICHT GELÖSCHT: Löschen geht nur im Gespräch mit Frank nach seinem ausdrücklichen Ja, nie in einem Hintergrundlauf " +
        "oder im Agentenkanal. Nenne es als Vorschlag.";
    private const string NichtZugestimmt = "NICHTS GELÖSCHT: Frank hat nicht zugestimmt. Bestätige kurz, dass nichts gelöscht wurde.";

    private static JSONObjekt Ohne(JSONObjekt a, params string[] felder)
    {
        var r = new JSONObjekt(a);
        foreach (var f in felder) r.Remove(f);
        return r;
    }

    /// <summary>Die Prüfung vor jedem Werkzeugaufruf des Modells. eigen = dieser Rechner führt das Werkzeug selbst aus (Windows-Werkzeug oder AblageAbgleich).
    /// worte = Franks Worte der Nachricht, zu der das Werkzeug läuft: Sein Ja dort bestätigt.</summary>
    public static async Task<Entscheidung> Pruefe(string werkzeug, JSONObjekt a, JSONObjekt? schema, bool eigen)
    {
        var code = Wort(a.GetValueOrDefault(Feld)).Trim().ToUpperInvariant();
        JarvisAgent.FranksNachricht? jetzt = AgentenKanal.ImLauf ? null : JarvisAgent.AktuelleFranksNachricht;
        var worte = JarvisAgent.FranksWorte;
        // Rückfrage des Handys: Das Handy prüft Code und Angaben, der Rechner zusätzlich, dass Franks Ja aus seiner direkt nächsten Nachricht kommt.
        // Werkzeuge, die der Rechner selbst ausführt, erreicht der Code des Handys nur, wenn er genau für dieses Werkzeug mit diesen Angaben ausgegeben
        // wurde (der AblageAbgleich gab an das Handy ab); sonst gilt der eigene Schutz unten, der fremde Code zählt dort nicht.
        var sauber = Ohne(a, Feld, FrankHatBestaetigt);
        var schluessel = Schluessel(sauber);
        var h = code.Length == 0 ? null : Mit(() => handy.GetValueOrDefault(code));
        if (!eigen || (h != null && h.Werkzeug == werkzeug && h.Schluessel == schluessel))
        {
            if (code.Length == 0) return Frei(sauber);
            if (jetzt is not { } n) return Stopp(Hintergrund, true);
            if (h != null)
            {
                if (h.Nachricht == n)
                    return Stopp("NOCH NICHTS GELÖSCHT: Erst Frank fragen und seine Antwort abwarten; ruf das Werkzeug erst nach seinem Ja in seiner nächsten Nachricht wieder auf.", true);
                if (h.Nachricht.Gespraech != n.Gespraech || n.Nummer != h.Nachricht.Nummer + 1)
                {
                    Verfallen(code);
                    return Stopp("NICHTS GELÖSCHT, RÜCKFRAGE VERFALLEN: Franks Ja muss in seiner direkt nächsten Nachricht nach der Rückfrage kommen. " +
                        "Ruf das Werkzeug ohne Code erneut auf, frag Frank und warte seine Antwort ab.", true);
                }
            }
            switch (Antwort(worte))
            {
                case false:
                    Verfallen(code);
                    return Stopp(NichtZugestimmt);
                case null:
                    // Die Rückfrage gilt nur für Franks direkt nächste Nachricht: Unklares lässt sie verfallen, es braucht eine neue.
                    Verfallen(code);
                    return Stopp("NOCH NICHTS GELÖSCHT: Franks letzte Antwort war kein eindeutiges Ja. Ruf das Werkzeug ohne Code erneut auf " +
                        "und frag ihn noch einmal kurz und klar. Den Code nie vorlesen.", true);
                default:
                    return Frei(Ohne(a, FrankHatBestaetigt));
            }
        }

        if (Loescht(werkzeug, sauber, schema) is not { } was) return Frei(sauber);
        if (jetzt is not { } nachricht) return Stopp(Hintergrund, true);
        // Wiederholung eines schon bestätigten Löschens (Netzabbruch, Retry): nie ein zweites Mal löschen. Ohne Code gilt das nur innerhalb derselben
        // Nachricht von Frank (derselbe Aufruf doppelt im selben Zug); später ist es ein neuer Wunsch und fragt neu.
        if (Mit(() => verbraucht.Where(x => x.Value.Werkzeug == werkzeug && x.Value.Schluessel == schluessel && (x.Key == code || x.Value.Nachricht == nachricht)).Select(x => x.Value).FirstOrDefault()) is { } v)
            return Stopp("WIEDERHOLUNG ERKANNT: Dieses Löschen ist nach Franks Ja schon ausgeführt, es wird nichts ein zweites Mal gelöscht. " +
                (v.Ergebnis != null ? $"Ergebnis damals: {v.Ergebnis}" : "Es läuft womöglich noch; prüfe das Ergebnis mit dem passenden Lese-Werkzeug."));
        // Ziel fehlt oder ist mehrdeutig: Frank nicht erst um ein Ja bitten, das ins Leere ginge; das Modell bekommt gleich den Grund (wie NichtMoeglich am Handy).
        var (vorschau, grund) = await Vorschau(werkzeug, sauber);
        if (grund != null) return Stopp($"NICHTS AUSGEFÜHRT, vorher ist etwas zu klären: {grund}", true);
        Entscheidung Frage(string vorweg) => Rueckfrage(werkzeug, was, schluessel, nachricht, vorschau, vorweg);
        // Die offene Rückfrage: über den Code oder über Werkzeug und Angaben in diesem Gespräch (der Code reist im Verlauf nicht sicher mit).
        // Suchen, prüfen und austragen in einem Zug: Zwei gleiche Aufrufe im selben Schritt löschten sonst beide.
        var (urteil, k) = Mit(() =>
        {
            var (kennung, o) = code.Length > 0 && offen.GetValueOrDefault(code) is { } mitCode && mitCode.Werkzeug == werkzeug && mitCode.Schluessel == schluessel ? (code, mitCode)
                : offen.Where(x => x.Value.Nachricht.Gespraech == nachricht.Gespraech && x.Value.Werkzeug == werkzeug && x.Value.Schluessel == schluessel)
                    .Select(x => (x.Key, (Offen?)x.Value)).FirstOrDefault();
            if (o == null) return ("fehlt", "");
            if (o.Nachricht == nachricht) return ("zufrueh", "");
            offen.Remove(kennung);
            // Bestätigen kann nur Franks direkt nächste Nachricht nach der Rückfrage; danach verfällt sie und es wird neu gefragt.
            if (o.Nachricht.Gespraech != nachricht.Gespraech || nachricht.Nummer != o.Nachricht.Nummer + 1) return ("verfallen", "");
            var ja = Antwort(worte);
            if (ja == false) return ("nein", "");
            if (ja == null) return ("unklar", "");
            // Hat sich inzwischen geändert, was verloren ginge, oder ist es erst jetzt bekannt, fragt Jarvis neu.
            if (vorschau != o.Vorschau) return ("geaendert", "");
            verbraucht[kennung] = new Verbraucht(werkzeug, schluessel, DateTime.UtcNow, nachricht, null);
            return ("ja", kennung);
        });
        switch (urteil)
        {
            case "fehlt":
                return Frage(code.Length == 0 ? "" : "Der mitgeschickte Code passt nicht (abgelaufen, schon benutzt oder andere Angaben). ");
            case "zufrueh":
                return Stopp("NOCH NICHTS GELÖSCHT: Erst Frank fragen und seine Antwort abwarten; ruf das Werkzeug erst nach seinem Ja wieder auf.", true);
            case "verfallen": return Frage("Die frühere Rückfrage ist verfallen (Franks Ja kam nicht in seiner direkt nächsten Nachricht). ");
            case "nein": return Stopp(NichtZugestimmt);
            case "unklar": return Frage("Franks letzte Antwort war kein eindeutiges Ja. ");
            case "geaendert": return Frage("Seit der Rückfrage hat sich geändert, was verloren ginge. ");
        }
        Log("system", $"Löschschutz: {werkzeug} nach Franks Ja freigegeben", wo: "Löschschutz", werkzeug: werkzeug);
        return Frei(sauber, k);
    }

    /// <summary>Merkt die Rückfrage und liefert den Text dafür ans Modell (Wortlaut wie im Gespräch am Handy).</summary>
    private static Entscheidung Rueckfrage(string werkzeug, string was, string schluessel, JarvisAgent.FranksNachricht nachricht, string? vorschau, string vorweg)
    {
        const string zeichen = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        var neu = new string(Enumerable.Range(0, 6).Select(_ => zeichen[Random.Shared.Next(zeichen.Length)]).ToArray());
        Mit(() =>
        {
            // Es gilt immer nur der jüngste offene Wunsch mit denselben Angaben.
            foreach (var k in offen.Where(x => x.Value.Werkzeug == werkzeug && x.Value.Schluessel == schluessel).Select(x => x.Key).ToList()) offen.Remove(k);
            offen[neu] = new Offen(werkzeug, schluessel, DateTime.UtcNow, nachricht, vorschau);
            return 0;
        });
        Log("system", $"Löschschutz: Rückfrage zu {werkzeug}", wo: "Löschschutz", werkzeug: werkzeug);
        return Stopp($"RÜCKFRAGE NÖTIG, NICHTS AUSGEFÜHRT. {vorweg}Das geht nur nach Franks ausdrücklichem Ja (Schutz vor Hörfehlern). " +
            $"Frag Frank jetzt kurz und klar, ob er das wirklich will: {was}." + (vorschau != null ? $" Betroffen: {vorschau}." : "") +
            $" Sagt Frank in seiner nächsten Nachricht ausdrücklich ja, ruf {werkzeug} mit genau denselben Angaben erneut auf (der Code ist dann nicht nötig, " +
            $"schadet aber nicht: {Feld} \"{neu}\"). Sagt er nein, etwas anderes oder ist die Antwort unklar: nichts ausführen. Den Code nie vorlesen.");
    }

    /// <summary>Was beim Löschen hier verloren ginge, für die Rückfrage (null = nicht bekannt); Grund != null: So geht das Löschen gar nicht.</summary>
    private static Task<(string? Was, string? Grund)> Vorschau(string werkzeug, JSONObjekt a) => Haupt.Auf(() => Task.FromResult(werkzeug switch
    {
        "ablage_loeschen" or "prompt_speichern" => AblageAbgleich.Shared.LoeschVorschau(werkzeug, a),
        "erinnerung_speichern" => ErinnerungWerkzeuge.LoeschVorschau(a),
        _ => (null, null),
    }));

    /// <summary>Nach dem Werkzeug: Ergebnis einer bestätigten Löschung für Wiederholungen merken; eine Rückfrage des Handys samt Code der Nachricht
    /// zuordnen. Gescheitert oder nicht ausgeführt (Fehler, Rückfrage des Handys), gilt der Code nicht als verbraucht: Ein erneuter Wunsch fragt dann neu.</summary>
    public static void NachErgebnis(string werkzeug, JSONObjekt args, string? code, WerkzeugErgebnis e)
    {
        if (code != null)
            Mit(() =>
            {
                if (e.Fehler || IstRueckfrage(e.Text)) verbraucht.Remove(code);
                else if (verbraucht.TryGetValue(code, out var v)) verbraucht[code] = v with { Ergebnis = e.Text.Schnitt(400) };
                return 0;
            });
        if (AgentenKanal.ImLauf || HandyTools.LoeschCode(e.Text) is not { } handyCode || JarvisAgent.AktuelleFranksNachricht is not { } nachricht) return;
        var k = Schluessel(Ohne(args, Feld, FrankHatBestaetigt));
        Mit(() => handy[handyCode] = new HandyRueckfrage(werkzeug, k, DateTime.UtcNow, nachricht));
    }
}
