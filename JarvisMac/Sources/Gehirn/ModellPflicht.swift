import Foundation

/// Diese Arbeit darf nur mit `modell` laufen (Videoanalyse, Suno, CAD Skill: GPT-6.3 Astra, Franks Nachträge vom 12.12.2026,
/// Handy `auth/ModellPflicht.kt`). Jede Codex-Anfrage für dieses Modell gilt erst als ausgeführt, wenn der Server in `response.model`
/// genau dieses Modell meldet; sonst bricht sie ab, statt still mit einem anderen Modell weiterzumachen.
/// Kotlins Coroutine-Kontext ist hier ein `@TaskLocal`: Er gilt innerhalb von `withValue` und für alle Kind-Aufgaben daraus.
struct ModellPflicht: Sendable, Equatable {
    static let astra = "gpt-6.3-astra"
    static let astraPflichtig = ModellPflicht(modell: astra)
    /// Gezielte Suche (Nadel im Heuhaufen, Handy 1.8.1066–1.8.1067): Claude Opus 5.6 über den Anthropic-Schlüssel, ohne Ersatzmodell.
    static let opus = "claude-opus-5-6"
    static let opusPflichtig = ModellPflicht(modell: opus)

    let modell: String
    var label: String { let w = ModellWahl.zu(modell); return w.id == modell ? w.name : modell }

    /// Die Pflicht des laufenden Ablaufs (nil = freie Modellwahl).
    @TaskLocal static var aktuell: ModellPflicht?

    /// Stimmt die Modellangabe des Servers mit dem verlangten Modell überein? Nur genau die Kennung oder mit Datum (OpenAI …-JJJJ-MM-TT,
    /// Anthropic …-JJJJMMTT), nie „-mini“ o. Ä.
    func bestaetigt(_ gemeldet: String?) -> Bool {
        guard let g = gemeldet?.trimmingCharacters(in: .whitespacesAndNewlines), !g.isEmpty, g == gemeldet else { return false }
        if g == modell { return true }
        guard g.hasPrefix(modell + "-") else { return false }
        return g.dropFirst(modell.count).range(of: #"^-(\d{4}-\d{2}-\d{2}|\d{8})$"#, options: .regularExpression) != nil
    }

    /// Wer das Modell liefert, für die Meldung („Anthropic“ oder „OpenAI“).
    var anbieterLabel: String { ModellWahl.alle.first { $0.id == modell }?.anbieter == .anthropic ? "Anthropic" : "OpenAI" }

    func fehler(_ gemeldet: String?) -> AnbieterFehler {
        let leer = gemeldet?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true
        return .pflicht(leer
            ? "\(anbieterLabel) hat nicht bestätigt, dass \(label) antwortet. Die Aufgabe wurde deshalb nicht mit einem anderen Modell ausgeführt; bitte gleich noch einmal versuchen."
            : "\(anbieterLabel) hat statt \(label) das Modell „\(gemeldet ?? "")“ geliefert. Die Aufgabe wurde deshalb nicht ausgeführt.")
    }
}

/// Ein Werkzeug (Suno, CAD Skill) verlangt GPT-6.3 Astra, die Runde läuft aber mit einem anderen Modell: `anfordern()` merkt das
/// für die Runde vor; sie läuft danach automatisch noch einmal mit Astra. Werkzeuge laufen parallel, deshalb mit Sperre.
final class AstraAnforderung: @unchecked Sendable {
    private let sperre = NSLock()
    private var verlangt = false

    @TaskLocal static var aktuell: AstraAnforderung?

    func anfordern() { sperre.withLock { verlangt = true } }
    /// Liest und löscht die Vormerkung.
    func abholen() -> Bool { sperre.withLock { let v = verlangt; verlangt = false; return v } }
}
