import Foundation

/// Suno, CAD Skill und Videoanalyse laufen in Jarvis nur mit GPT-6.3 Astra (Franks Nachträge vom 12.12.2026, Handy
/// `faehigkeit/AstraPflicht.kt`). Läuft eine Runde mit einem anderen Chat-Modell (Jarvis hat die Aufgabe vorab nicht erkannt), lehnt das
/// Werkzeug ab, bevor es etwas tut; die Runde läuft danach automatisch noch einmal mit Astra. Nie still mit einem anderen Modell weiterarbeiten.
enum AstraPflicht {
    static let hinweis = "Ich habe das Modell auf GPT‑6.3 Astra geändert."
    static let ohneAnmeldung = "Video, Suno und CAD Skill laufen nur mit GPT‑6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden."
    static let neustartOhneAnmeldung = "Suno und CAD Skill laufen nur mit GPT‑6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst mit ChatGPT verbinden."

    /// nil = die Runde läuft nachweislich mit Astra (Modellpflicht); sonst die Ablehnung für das Modell.
    static func pruefen(_ bereich: String) -> WerkzeugErgebnis? {
        if ModellPflicht.aktuell?.modell == ModellPflicht.astra { return nil }
        guard let anforderung = AstraAnforderung.aktuell else {
            return WerkzeugErgebnis(text: "Abgelehnt: \(bereich) läuft in Jarvis nur mit GPT-6.3 Astra, und das ließ sich hier nicht sicherstellen. Sag Frank, er möge es im Jarvis-Chat erneut versuchen.", fehler: true)
        }
        anforderung.anfordern()
        return WerkzeugErgebnis(text: "Abgelehnt, nichts ausgeführt: \(bereich) läuft in Jarvis nur mit GPT-6.3 Astra. Jarvis wiederholt Franks Nachricht gleich automatisch mit GPT-6.3 Astra. " +
            "Rufe keine weiteren Werkzeuge auf und antworte nur: „Einen Moment, ich wechsle zu GPT-6.3 Astra.“", fehler: true)
    }

    /// Erkennt am Wortlaut Arbeit mit Suno („Zuno“) oder dem CAD Skill („Cutskill“), damit die Runde gleich mit Astra beginnt.
    private static let stichworte = try! NSRegularExpression(pattern: #"\b(suno|zuno|suhno|sunoh)\b|\b(cad|kad|cut|katt)[ -]?skills?\b"#, options: [.caseInsensitive])
    static func stichwort(_ text: String) -> Bool {
        stichworte.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)) != nil
    }
}
