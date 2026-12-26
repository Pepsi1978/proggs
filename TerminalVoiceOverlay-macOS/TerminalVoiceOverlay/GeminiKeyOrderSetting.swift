import Foundation

/// Welcher Gemini-Schluessel bei der Transkription zuerst gefragt wird. Der
/// jeweils andere springt ein, wenn der erste am Limit ist oder abgelehnt wird.
///   "free" — GEMINI_TRANSCRIBE_API_KEY (Gratis-Projekt), Voreinstellung
///   "paid" — Schluessel aus dem Einstellungsdialog, sonst GEMINI_API_KEY (Bezahl-Projekt)
/// Liegt wie der Modell-Schalter als Datei im SK-Ordner und wirkt sofort.
/// Wird nur einmal je Aufnahme gelesen, deshalb ohne Zwischenspeicher.
///
/// Portierung von TerminalVoiceOverlay-Windows/Services/GeminiKeyOrderSetting.cs.
enum GeminiKeyOrderSetting {

    static let free = "free"
    static let paid = "paid"

    /// Eintraege der Auswahl in beiden Einstellungsfenstern: Index 0 = free, 1 = paid.
    static let titles = [
        "Kostenloser Schlüssel, bei Limit der Bezahlschlüssel",
        "Bezahlschlüssel, bei Limit der kostenlose",
    ]

    static let hint = "Kostenlos sind am Tag 300 Diktate mit Transcribe 1 und 25 mit 3.5 Transcribe. "
        + "Mit dem Bezahlschlüssel kostet eine Stunde Sprache rund 0,19 $ (Transcribe 1) oder 0,31 $ (3.5). "
        + "Der kostenlose Schlüssel steht in SK/VoiceOverlays/.env (GEMINI_TRANSCRIBE_API_KEY), "
        + "der bezahlte im Feld „Gemini API Key“ oder dort als GEMINI_API_KEY."

    private static var path: String {
        (NSHomeDirectory() as NSString)
            .appendingPathComponent("SK/VoiceOverlays/gemini-key-order.txt")
    }

    static var paidFirst: Bool {
        (try? String(contentsOfFile: path, encoding: .utf8))?
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased() == paid
    }

    static func save(paidFirst: Bool) {
        let p = path
        try? FileManager.default.createDirectory(atPath: (p as NSString).deletingLastPathComponent,
                                                 withIntermediateDirectories: true)
        try? ((paidFirst ? paid : free) + "\n").write(toFile: p, atomically: true, encoding: .utf8)
    }
}
