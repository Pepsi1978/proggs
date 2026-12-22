using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Suno, Drucker-Skill und Videoanalyse laufen in Jarvis nur mit GPT-6.3 Astra (Franks Nachträge vom 12.12.2026, Handy
/// `faehigkeit/AstraPflicht.kt`). Läuft eine Runde mit einem anderen Chat-Modell (Jarvis hat die Aufgabe vorab nicht erkannt), lehnt das
/// Werkzeug ab, bevor es etwas tut; die Runde läuft danach automatisch noch einmal mit Astra. Nie still mit einem anderen Modell weiterarbeiten.</summary>
public static class AstraPflicht
{
    public const string HINWEIS = "Ich habe das Modell auf GPT‑6.3 Astra geändert.";
    public const string OhneAnmeldung = "Video, Suno und Drucker-Skill laufen nur mit GPT‑6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden.";
    public const string NeustartOhneAnmeldung = "Suno und Drucker-Skill laufen nur mit GPT‑6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden.";

    /// <summary>null = die Runde läuft nachweislich mit Astra (Modellpflicht); sonst die Ablehnung für das Modell.</summary>
    public static WerkzeugErgebnis? Pruefen(string bereich)
    {
        if (ModellPflicht.Aktuell?.Modell == ModellPflicht.Astra) return null;
        if (AstraAnforderung.Aktuell is not { } anforderung)
            return new WerkzeugErgebnis($"Abgelehnt: {bereich} läuft in Jarvis nur mit GPT-6.3 Astra, und das ließ sich hier nicht sicherstellen. Sag Frank, er möge es im Jarvis-Chat erneut versuchen.", true);
        anforderung.Anfordern();
        return new WerkzeugErgebnis($"Abgelehnt, nichts ausgeführt: {bereich} läuft in Jarvis nur mit GPT-6.3 Astra. Jarvis wiederholt Franks Nachricht gleich automatisch mit GPT-6.3 Astra. " +
            "Rufe keine weiteren Werkzeuge auf und antworte nur: „Einen Moment, ich wechsle zu GPT-6.3 Astra.“", true);
    }

    /// <summary>Erkennt am Wortlaut Arbeit mit Suno („Zuno“), damit die Runde gleich mit Astra beginnt (Handy 1.8.1094). „Drucker-Skill“ meint seit
    /// Handy 1.8.1093 den Skill im CLI am Rechner; der Drucker-Skill verlangt Astra erst beim Entwerfen (Werkzeug `drucker_skill`).</summary>
    private static readonly Regex Stichworte = new(@"\b(suno|zuno|suhno|sunoh)\b", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    public static bool Stichwort(string text) => Stichworte.IsMatch(text);
}
