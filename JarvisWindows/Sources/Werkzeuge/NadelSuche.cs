namespace JarvisWindows;

/// <summary>„Nadel im Heuhaufen“ (Franks Auftrag vom 12.12.2026, Handy `faehigkeit/NadelSuche.kt`): Verlangt Frank, in einem großen Bestand etwas
/// ganz Bestimmtes zu finden, führt Claude Opus 5.6 die Suche, nur für diese eine Runde (die Modellwahl in den Einstellungen bleibt). Das Chat-Modell
/// erkennt den Wunsch in natürlicher Sprache und ruft <see cref="WERKZEUG"/> vor jedem Suchzugriff auf; Jarvis wiederholt die Frage dann mit Opus
/// (vom Server bestätigt, ohne Ersatzmodell), auch wenn Opus schon gewählt ist. Fehlt Opus oder das nötige Suchwerkzeug, meldet Jarvis das, statt
/// still mit einem anderen Modell zu suchen. Astra-Pflicht (Video, Suno, CAD) geht vor.
/// Windows: Im Web sucht Opus mit seiner eingebauten Websuche (der Server von Anthropic, kein anderes Modell). web_suche des Handys liefe über die
/// ChatGPT-Websuche, also mit einem anderen Modell: Sie ist in der gezielten Suche gesperrt.</summary>
public static class NadelSuche
{
    public const string WERKZEUG = "gezielte_suche";
    public const string HINWEIS = "Für diese Suche wähle ich Claude Opus 5.6, weil es besonders gut darin ist, die Nadel im Heuhaufen zu finden.";

    /// <summary>Wie Opus sucht und antwortet (geht mit dem Neustart und mit der Bestätigung des Werkzeugs an Opus).</summary>
    public const string REGELN = "Führe die Suche selbst mit den vorhandenen Jarvis-Werkzeugen (deine eingebaute Websuche, web_seite_lesen, repo_lesen, ablage_lesen, mail_lesen, gedaechtnis_suchen …). " +
        "Hol nur die nötigen Treffer, lade keine ganzen Bestände und gib nichts an neue Dienste weiter. Prüfe jede Fundstelle nach (Seite lesen, Datei oder Eintrag öffnen). " +
        "Frank verlangt hier ausdrücklich überprüfbare Fundstellen: Antworte getrennt nach „Gefunden“ (mit Link, Dokument und Seite oder Repo-Pfad), " +
        "„Vermutung“ (als solche gekennzeichnet) und „Nicht gefunden“ (was du durchsucht hast). Erfinde keine Fundstelle.";

    private const string BESTAETIGT = "Bestätigt: Diese gezielte Suche läuft mit Claude Opus 5.6, Frank sieht den Hinweis schon. Suche jetzt. ";

    /// <summary>web_suche des Handys sucht über die ChatGPT-Websuche, also mit einem anderen Modell.</summary>
    private const string HANDY_WEBSUCHE = "web_suche";

    /// <summary>Die Runde im Jarvis-Chat oder Sprachgespräch. <see cref="Pflicht"/> = Neustart mit Opus (Modellpflicht: Server muss Opus melden,
    /// kein Ersatzmodell; Suche aktiv von Anfang an). Sonst verlangt das Werkzeug diesen Neustart, auch wenn Opus schon gewählt ist (nur so ist ein
    /// Ersatzmodell ausgeschlossen). Kotlins Coroutine-Kontext ist hier ein AsyncLocal wie bei <see cref="ModellPflicht"/>.</summary>
    public sealed class Lauf
    {
        public bool Pflicht { get; }
        /// <summary>Hat dieser Lauf die eingebaute Websuche des Modells? Ohne sie gibt es keine gezielte Websuche.</summary>
        public bool Websuche { get; }
        /// <summary>Neustart mit Opus vormerken: Ziel und Bestand für den Hinweis an Opus.</summary>
        public Action<string, string> Anfordern { get; }
        /// <summary>Opus oder das Suchwerkzeug fehlt: Jarvis antwortet mit genau diesem Text.</summary>
        public Action<string> Fehlt { get; }
        /// <summary>Den Hinweis einmal in den Chat schreiben, bevor gesucht wird.</summary>
        private readonly Func<Task> ansagen;

        private volatile bool aktiv;
        private volatile bool gesperrt;
        private int angesagt;

        /// <summary>Die Suche läuft nachweislich mit Opus: Hinweis vor dem ersten Werkzeug, web_suche des Handys gesperrt.</summary>
        public bool Aktiv => aktiv;
        /// <summary>Neustart verlangt oder nicht verfügbar: In dieser Runde sucht kein anderes Modell mehr.</summary>
        public bool Gesperrt { get => gesperrt; set => gesperrt = value; }

        public Lauf(bool pflicht, bool websuche, Action<string, string> anfordern, Action<string> fehlt, Func<Task> ansagen)
        {
            Pflicht = pflicht;
            Websuche = websuche;
            Anfordern = anfordern;
            Fehlt = fehlt;
            this.ansagen = ansagen;
            aktiv = pflicht;
        }

        public async Task AnsagenEinmal()
        {
            if (Interlocked.CompareExchange(ref angesagt, 1, 0) == 0) await ansagen();
        }

        /// <summary>Vor jedem Werkzeugaufruf der Runde: null = ausführen, sonst der Grund der Ablehnung.</summary>
        public async Task<string?> VorWerkzeug(string name)
        {
            if (name == WERKZEUG) return null;
            if (gesperrt) return "Abgelehnt, nichts ausgeführt: Diese gezielte Suche führt nur Claude Opus 5.6. Rufe keine weiteren Werkzeuge auf.";
            if (aktiv && name == HANDY_WEBSUCHE)
                return "Abgelehnt, nichts ausgeführt: web_suche des Handys sucht mit einem anderen Modell. Nutze für diese gezielte Suche deine eingebaute Websuche.";
            if (aktiv) await AnsagenEinmal();
            return null;
        }

        private static readonly AsyncLocal<Lauf?> wert = new();
        /// <summary>Die gezielte Suche des laufenden Ablaufs (null = keine: Agentenkanal, Helfer, Programmierauftrag, Astra-Pflicht).</summary>
        public static Lauf? Aktuell => wert.Value;
        public static void Setzen(Lauf? l) => wert.Value = l;
    }

    /// <summary>Was für <paramref name="bestand"/> fehlt, für Frank in einem Satz; null = Opus und das Suchwerkzeug sind da.</summary>
    public static string? Fehlendes(string bestand, bool anthropicSchluessel, bool websuche)
    {
        if (!anthropicSchluessel)
            return "Für diese gezielte Suche bräuchte ich Claude Opus 5.6, aber in Jarvis ist kein Anthropic-API-Schlüssel eingetragen (Einstellungen → Jarvis' Kopf). Ich habe deshalb nicht gesucht und kein anderes Modell genommen.";
        if (IstWeb(bestand) && !websuche)
            return "Für die gezielte Websuche mit Claude Opus 5.6 fehlt hier die eingebaute Websuche; die Websuche des Handys würde mit einem anderen Modell suchen. Ich habe deshalb nicht gesucht.";
        return null;
    }

    public static bool IstWeb(string bestand) => bestand.Trim().ToLowerInvariant() is "web" or "internet";

    /// <summary>Hinweis an Opus beim Neustart.</summary>
    public static string Auftrag(string ziel, string bestand)
    {
        var b = bestand.Trim();
        return "\n\n(Gezielte Suche, Nadel im Heuhaufen: Jarvis hat dich, Claude Opus 5.6, für diese Suche gewählt; Frank sieht das schon. " +
               $"Suchziel laut erster Einschätzung: {ziel.Trim().Kappe(400)}. Bestand: {(b.Length == 0 ? "nicht genannt" : b).Kappe(60)}. {REGELN})";
    }

    /// <summary>Das Werkzeug: Annahme, Bestätigung oder ehrliche Absage.</summary>
    public static async Task<WerkzeugErgebnis> Pruefen(string ziel, string bestand)
    {
        if (Lauf.Aktuell is not { } lauf)
            return new WerkzeugErgebnis("Die gezielte Suche mit Claude Opus 5.6 gibt es nur im Jarvis-Chat und Sprachgespräch.", true);
        if (string.IsNullOrWhiteSpace(ziel))
            return new WerkzeugErgebnis("Kein Suchziel: Frag Frank gezielt, was genau gefunden werden soll, statt zu suchen.", true);
        if (lauf.Gesperrt) return new WerkzeugErgebnis("Schon angenommen: Rufe keine weiteren Werkzeuge auf.");
        if (Fehlendes(bestand, Einstellungen.Shared.Zugang.Anthropic.Length > 0, lauf.Websuche) is { } grund)
        {
            lauf.Gesperrt = true;
            lauf.Fehlt(grund);
            return new WerkzeugErgebnis($"Nicht verfügbar, nichts gesucht: {grund} Suche nicht mit einem anderen Modell oder Werkzeug weiter; antworte nur mit diesem Hinweis.", true);
        }
        // Läuft die Runde schon mit Opus unter Modellpflicht: Hinweis (falls noch nicht), dann sucht Opus selbst.
        if (lauf.Aktiv)
        {
            await lauf.AnsagenEinmal();
            return new WerkzeugErgebnis(BESTAETIGT + REGELN);
        }
        lauf.Gesperrt = true;
        lauf.Anfordern(ziel, bestand);
        return new WerkzeugErgebnis("Angenommen, noch nichts gesucht: Jarvis führt diese Suche gleich automatisch mit Claude Opus 5.6. " +
                                    "Rufe keine weiteren Werkzeuge auf und antworte nur: „Einen Moment, ich wechsle zu Claude Opus 5.6.“");
    }

    /// <summary>Das Werkzeug im Jarvis-Chat und Sprachgespräch (nicht im Agentenkanal, nicht in Helfern, nicht bei Programmieraufträgen).</summary>
    public static IReadOnlyList<LokalesWerkzeug> Alle { get; } = new[]
    {
        new LokalesWerkzeug(new WerkzeugDefinition(WERKZEUG,
            "Jarvis: Vor einer gezielten Suche nach etwas ganz Bestimmtem in einem großen Bestand (Nadel im Heuhaufen) zuerst und allein aufrufen, vor jedem Suchzugriff. " +
            "Jarvis führt die Suche dann mit Claude Opus 5.6 (nur für diese Suche). Nicht für gewöhnliche Webfragen, Zusammenfassungen oder kleines Nachschlagen. " +
            "Ohne konkretes Suchziel nicht aufrufen, sondern Frank gezielt fragen. " +
            "Verlangt Frank, in einem großen Bestand etwas ganz Bestimmtes zu finden (exakter Originalbeleg im Web, eine bestimmte Passage in vielen oder langen Dokumenten, " +
            "ein konkreter Eintrag in einer umfangreichen Ablage, eine bestimmte Stelle im Repository), rufst du " + WERKZEUG + " zuerst und allein auf, vor jedem Suchwerkzeug. " +
            "Nicht bei einem bloßen „such mal“, gewöhnlichen Webfragen, Zusammenfassungen oder kleinem Nachschlagen. Fehlt das konkrete Suchziel, frag Frank gezielt danach, statt zu suchen.",
            new JSONObjekt
            {
                ["type"] = "object",
                ["properties"] = new JSONObjekt
                {
                    ["ziel"] = new JSONObjekt { ["type"] = "string", ["description"] = "Was genau gefunden werden soll, in Franks Sinn (z. B. „der Originalwortlaut des Zitats … mit Quelle“)." },
                    ["bestand"] = new JSONObjekt { ["type"] = "string", ["description"] = "Wo gesucht wird: web, dokumente, ablage, repo, mails, gedaechtnis oder sonstiges." },
                },
                ["required"] = new List<object?> { "ziel", "bestand" },
            }), a => Pruefen(a.Text("ziel") ?? "", a.Text("bestand") ?? "")),
    };
}
