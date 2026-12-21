using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Diese Arbeit darf nur mit <see cref="Modell"/> laufen (Videoanalyse, Suno, CAD Skill: GPT-6.3 Astra, Franks Nachträge vom 12.12.2026,
/// Handy `auth/ModellPflicht.kt`). Jede Codex-Anfrage für dieses Modell gilt erst als ausgeführt, wenn der Server in `response.model` genau
/// dieses Modell meldet; sonst bricht sie ab, statt still mit einem anderen Modell weiterzumachen.
/// Kotlins Coroutine-Kontext ist hier ein AsyncLocal: Er gilt für den Lauf, der ihn setzt, und alles, was daraus startet.</summary>
public sealed class ModellPflicht
{
    public const string Astra = "gpt-6.3-astra";
    public static ModellPflicht AstraPflichtig => new(Astra);
    /// <summary>Gezielte Suche (Nadel im Heuhaufen): Claude Opus 5.6 über den Anthropic-Schlüssel, ohne Ersatzmodell.</summary>
    public const string Opus = "claude-opus-5-6";
    public static ModellPflicht OpusPflichtig => new(Opus);

    public string Modell { get; }
    public string Label => ModellWahl.Zu(Modell) is { } w && w.Id == Modell ? w.Name : Modell;

    public ModellPflicht(string modell) { Modell = modell; }

    private static readonly AsyncLocal<ModellPflicht?> wert = new();
    /// <summary>Die Pflicht des laufenden Ablaufs (null = freie Modellwahl).</summary>
    public static ModellPflicht? Aktuell => wert.Value;
    /// <summary>Setzt die Pflicht für den aufrufenden Ablauf und alles, was er danach startet (wie withContext(ModellPflicht(…))).</summary>
    public static void Setzen(ModellPflicht? p) => wert.Value = p;

    /// <summary>Stimmt die Modellangabe des Servers mit dem verlangten Modell überein? Nur genau die Kennung oder mit Datum (OpenAI …-JJJJ-MM-TT,
    /// Anthropic …-JJJJMMTT), nie „-mini“ o. Ä.</summary>
    public bool Bestaetigt(string? gemeldet) => !string.IsNullOrWhiteSpace(gemeldet) &&
        Regex.IsMatch(gemeldet, "^" + Regex.Escape(Modell) + @"(-\d{4}-\d{2}-\d{2}|-\d{8})?$");

    /// <summary>Wer das Modell liefert, für die Meldung („Anthropic“ oder „OpenAI“).</summary>
    public string AnbieterLabel => ModellWahl.Alle.FirstOrDefault(w => w.Id == Modell)?.Anbieter == Anbieter.Anthropic ? "Anthropic" : "OpenAI";

    public AnbieterFehler Fehler(string? gemeldet) => AnbieterFehler.Pflicht(string.IsNullOrWhiteSpace(gemeldet)
        ? $"{AnbieterLabel} hat nicht bestätigt, dass {Label} antwortet. Die Aufgabe wurde deshalb nicht mit einem anderen Modell ausgeführt; bitte gleich noch einmal versuchen."
        : $"{AnbieterLabel} hat statt {Label} das Modell „{gemeldet}“ geliefert. Die Aufgabe wurde deshalb nicht ausgeführt.");
}

/// <summary>Ein Werkzeug (Suno, CAD Skill) verlangt GPT-6.3 Astra, die Runde läuft aber mit einem anderen Modell: <see cref="Anfordern"/> merkt das
/// für die Runde vor; sie läuft danach automatisch noch einmal mit Astra.</summary>
public sealed class AstraAnforderung
{
    public Action Anfordern { get; }
    public AstraAnforderung(Action anfordern) { Anfordern = anfordern; }

    private static readonly AsyncLocal<AstraAnforderung?> wert = new();
    public static AstraAnforderung? Aktuell => wert.Value;
    public static void Setzen(AstraAnforderung? a) => wert.Value = a;
}
