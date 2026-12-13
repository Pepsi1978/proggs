using System.Text.RegularExpressions;

namespace JarvisWindows;

/// <summary>Suno, CAD Skill und Videoanalyse laufen in Jarvis nur mit GPT-6.3 Astra (Franks Nachträge vom 12.12.2026, Handy
/// `faehigkeit/AstraPflicht.kt`). Läuft eine Runde mit einem anderen Chat-Modell (Jarvis hat die Aufgabe vorab nicht erkannt), lehnt das
/// Werkzeug ab, bevor es etwas tut; die Runde läuft danach automatisch noch einmal mit Astra. Nie still mit einem anderen Modell weiterarbeiten.</summary>
public static class AstraPflicht
{
    public const string HINWEIS = "Ich habe das Modell auf GPT‑6.3 Astra geändert.";
    public const string OhneAnmeldung = "Video, Suno und CAD Skill laufen nur mit GPT‑6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden.";
    public const string NeustartOhneAnmeldung = "Suno und CAD Skill laufen nur mit GPT‑6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden.";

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

    /// <summary>Erkennt am Wortlaut Arbeit mit Suno („Zuno“) oder dem CAD Skill („Cutskill“), damit die Runde gleich mit Astra beginnt.</summary>
    private static readonly Regex Stichworte = new(@"\b(suno|zuno|suhno|sunoh)\b|\b(cad|kad|cut|katt)[ -]?skills?\b", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    public static bool Stichwort(string text) => Stichworte.IsMatch(text);
}
