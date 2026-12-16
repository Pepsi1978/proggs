import Foundation

/// „Nadel im Heuhaufen“ (Franks Auftrag vom 12.12.2026, Handy `faehigkeit/NadelSuche.kt` 1.8.1066–1.8.1067, Windows `NadelSuche.cs`):
/// Verlangt Frank, in einem großen Bestand etwas ganz Bestimmtes zu finden, führt Claude Opus 5.5 die Suche, nur für diese eine Runde
/// (die Modellwahl in den Einstellungen bleibt). Das Chat-Modell erkennt den Wunsch in natürlicher Sprache und ruft `werkzeug` vor jedem
/// Suchzugriff auf; Jarvis wiederholt die Frage dann mit Opus (vom Server bestätigt, ohne Ersatzmodell), auch wenn Opus schon gewählt ist.
/// Fehlt Opus oder das nötige Suchwerkzeug, meldet Jarvis das, statt still mit einem anderen Modell zu suchen. Astra-Pflicht (Video, Suno,
/// CAD) geht vor.
/// Mac: Im Web sucht Opus mit seiner eingebauten Websuche (der Server von Anthropic, kein anderes Modell). web_suche des Handys liefe über die
/// ChatGPT-Websuche, also mit einem anderen Modell: Sie ist in der gezielten Suche gesperrt.
enum NadelSuche {
    static let werkzeug = "gezielte_suche"
    static let hinweis = "Für diese Suche wähle ich Claude Opus 5.5, weil es besonders gut darin ist, die Nadel im Heuhaufen zu finden."

    /// Wie Opus sucht und antwortet (geht mit dem Neustart und mit der Bestätigung des Werkzeugs an Opus).
    static let regeln = "Führe die Suche selbst mit den vorhandenen Jarvis-Werkzeugen (deine eingebaute Websuche, web_seite_lesen, repo_lesen, ablage_lesen, mail_lesen, gedaechtnis_suchen …). " +
        "Hol nur die nötigen Treffer, lade keine ganzen Bestände und gib nichts an neue Dienste weiter. Prüfe jede Fundstelle nach (Seite lesen, Datei oder Eintrag öffnen). " +
        "Frank verlangt hier ausdrücklich überprüfbare Fundstellen: Antworte getrennt nach „Gefunden“ (mit Link, Dokument und Seite oder Repo-Pfad), " +
        "„Vermutung“ (als solche gekennzeichnet) und „Nicht gefunden“ (was du durchsucht hast). Erfinde keine Fundstelle."

    private static let bestaetigt = "Bestätigt: Diese gezielte Suche läuft mit Claude Opus 5.5, Frank sieht den Hinweis schon. Suche jetzt. "

    /// web_suche des Handys sucht über die ChatGPT-Websuche, also mit einem anderen Modell.
    private static let handyWebsuche = "web_suche"

    /// Die Runde im Jarvis-Chat oder Sprachgespräch. `pflicht` = Neustart mit Opus (Modellpflicht: Server muss Opus melden, kein Ersatzmodell;
    /// Suche aktiv von Anfang an). Sonst verlangt das Werkzeug diesen Neustart, auch wenn Opus schon gewählt ist (nur so ist ein Ersatzmodell
    /// ausgeschlossen). Werkzeuge laufen parallel in einer TaskGroup: Der Zustand liegt deshalb hier mit Sperre (wie `AstraAnforderung`),
    /// die Runde holt Neustart-Wunsch und Absage nach dem Lauf ab. Kotlins Coroutine-Kontext ist hier ein `@TaskLocal`.
    final class Lauf: @unchecked Sendable {
        let pflicht: Bool
        /// Hat dieser Lauf die eingebaute Websuche des Modells? Ohne sie gibt es keine gezielte Websuche.
        let websuche: Bool
        /// Den Hinweis einmal in den Chat schreiben, bevor gesucht wird.
        private let ansagen: @Sendable () async -> Void

        private let sperre = NSLock()
        private var _aktiv: Bool
        private var _gesperrt = false
        private var _angesagt = false
        private var _neustart: (ziel: String, bestand: String)?
        private var _fehlt: String?

        @TaskLocal static var aktuell: Lauf?

        init(pflicht: Bool, websuche: Bool, ansagen: @escaping @Sendable () async -> Void) {
            self.pflicht = pflicht
            self.websuche = websuche
            self.ansagen = ansagen
            _aktiv = pflicht
        }

        /// Die Suche läuft nachweislich mit Opus: Hinweis vor dem ersten Werkzeug, web_suche des Handys gesperrt.
        var aktiv: Bool { sperre.withLock { _aktiv } }
        /// Neustart verlangt oder nicht verfügbar: In dieser Runde sucht kein anderes Modell mehr.
        var gesperrt: Bool { sperre.withLock { _gesperrt } }

        /// Neustart mit Opus vormerken (Ziel und Bestand für den Hinweis an Opus) und den Lauf sperren.
        func anfordern(ziel: String, bestand: String) { sperre.withLock { _gesperrt = true; _neustart = (ziel, bestand) } }
        /// Opus oder das Suchwerkzeug fehlt: Jarvis antwortet mit genau diesem Text.
        func fehlt(_ grund: String) { sperre.withLock { _gesperrt = true; _fehlt = grund } }
        /// Liest und löscht den Neustart-Wunsch.
        func neustartAbholen() -> (ziel: String, bestand: String)? { sperre.withLock { let n = _neustart; _neustart = nil; return n } }
        /// Der Grund, aus dem nicht gesucht wurde (nil = nichts fehlt).
        var fehltGrund: String? { sperre.withLock { _fehlt } }

        func ansagenEinmal() async {
            let jetzt = sperre.withLock { () -> Bool in
                if _angesagt { return false }
                _angesagt = true
                return true
            }
            if jetzt { await ansagen() }
        }

        /// Vor jedem Werkzeugaufruf der Runde: nil = ausführen, sonst der Grund der Ablehnung.
        func vorWerkzeug(_ name: String) async -> String? {
            if name == NadelSuche.werkzeug { return nil }
            let (gesperrt, aktiv) = sperre.withLock { (_gesperrt, _aktiv) }
            if gesperrt { return "Abgelehnt, nichts ausgeführt: Diese gezielte Suche führt nur Claude Opus 5.5. Rufe keine weiteren Werkzeuge auf." }
            if aktiv && name == NadelSuche.handyWebsuche {
                return "Abgelehnt, nichts ausgeführt: web_suche des Handys sucht mit einem anderen Modell. Nutze für diese gezielte Suche deine eingebaute Websuche."
            }
            if aktiv { await ansagenEinmal() }
            return nil
        }
    }

    /// Was für `bestand` fehlt, für Frank in einem Satz; nil = Opus und das Suchwerkzeug sind da.
    static func fehlendes(bestand: String, anthropicSchluessel: Bool, websuche: Bool) -> String? {
        if !anthropicSchluessel {
            return "Für diese gezielte Suche bräuchte ich Claude Opus 5.5, aber in Jarvis ist kein Anthropic-API-Schlüssel eingetragen (Einstellungen → Jarvis' Kopf). Ich habe deshalb nicht gesucht und kein anderes Modell genommen."
        }
        if istWeb(bestand) && !websuche {
            return "Für die gezielte Websuche mit Claude Opus 5.5 fehlt hier die eingebaute Websuche; die Websuche des Handys würde mit einem anderen Modell suchen. Ich habe deshalb nicht gesucht."
        }
        return nil
    }

    static func istWeb(_ bestand: String) -> Bool {
        let b = bestand.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return b == "web" || b == "internet"
    }

    /// Hinweis an Opus beim Neustart.
    static func auftrag(ziel: String, bestand: String) -> String {
        let b = bestand.trimmingCharacters(in: .whitespacesAndNewlines)
        return "\n\n(Gezielte Suche, Nadel im Heuhaufen: Jarvis hat dich, Claude Opus 5.5, für diese Suche gewählt; Frank sieht das schon. " +
            "Suchziel laut erster Einschätzung: \(String(ziel.trimmingCharacters(in: .whitespacesAndNewlines).prefix(400))). " +
            "Bestand: \(String((b.isEmpty ? "nicht genannt" : b).prefix(60))). \(regeln))"
    }

    /// Das Werkzeug: Annahme, Bestätigung oder ehrliche Absage.
    static func pruefen(ziel: String, bestand: String, anthropicSchluessel: Bool) async -> WerkzeugErgebnis {
        guard let lauf = Lauf.aktuell else {
            return WerkzeugErgebnis(text: "Die gezielte Suche mit Claude Opus 5.5 gibt es nur im Jarvis-Chat und Sprachgespräch.", fehler: true)
        }
        if ziel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return WerkzeugErgebnis(text: "Kein Suchziel: Frag Frank gezielt, was genau gefunden werden soll, statt zu suchen.", fehler: true)
        }
        if lauf.gesperrt { return WerkzeugErgebnis(text: "Schon angenommen: Rufe keine weiteren Werkzeuge auf.") }
        if let grund = fehlendes(bestand: bestand, anthropicSchluessel: anthropicSchluessel, websuche: lauf.websuche) {
            lauf.fehlt(grund)
            return WerkzeugErgebnis(text: "Nicht verfügbar, nichts gesucht: \(grund) Suche nicht mit einem anderen Modell oder Werkzeug weiter; antworte nur mit diesem Hinweis.", fehler: true)
        }
        // Läuft die Runde schon mit Opus unter Modellpflicht: Hinweis (falls noch nicht), dann sucht Opus selbst.
        if lauf.aktiv {
            await lauf.ansagenEinmal()
            return WerkzeugErgebnis(text: bestaetigt + regeln)
        }
        lauf.anfordern(ziel: ziel, bestand: bestand)
        return WerkzeugErgebnis(text: "Angenommen, noch nichts gesucht: Jarvis führt diese Suche gleich automatisch mit Claude Opus 5.5. " +
            "Rufe keine weiteren Werkzeuge auf und antworte nur: „Einen Moment, ich wechsle zu Claude Opus 5.5.“")
    }

    /// Das Werkzeug im Jarvis-Chat und Sprachgespräch (nicht im Agentenkanal, nicht in Helfern, nicht bei Programmieraufträgen).
    static var alle: [LokalesWerkzeug] {
        [LokalesWerkzeug(definition: WerkzeugDefinition(name: werkzeug, beschreibung:
            "Jarvis: Vor einer gezielten Suche nach etwas ganz Bestimmtem in einem großen Bestand (Nadel im Heuhaufen) zuerst und allein aufrufen, vor jedem Suchzugriff. " +
            "Jarvis führt die Suche dann mit Claude Opus 5.5 (nur für diese Suche). Nicht für gewöhnliche Webfragen, Zusammenfassungen oder kleines Nachschlagen. " +
            "Ohne konkretes Suchziel nicht aufrufen, sondern Frank gezielt fragen. " +
            "Verlangt Frank, in einem großen Bestand etwas ganz Bestimmtes zu finden (exakter Originalbeleg im Web, eine bestimmte Passage in vielen oder langen Dokumenten, " +
            "ein konkreter Eintrag in einer umfangreichen Ablage, eine bestimmte Stelle im Repository), rufst du \(werkzeug) zuerst und allein auf, vor jedem Suchwerkzeug. " +
            "Nicht bei einem bloßen „such mal“, gewöhnlichen Webfragen, Zusammenfassungen oder kleinem Nachschlagen. Fehlt das konkrete Suchziel, frag Frank gezielt danach, statt zu suchen.",
            schema: [
                "type": "object",
                "properties": [
                    "ziel": ["type": "string", "description": "Was genau gefunden werden soll, in Franks Sinn (z. B. „der Originalwortlaut des Zitats … mit Quelle“)."],
                    "bestand": ["type": "string", "description": "Wo gesucht wird: web, dokumente, ablage, repo, mails, gedaechtnis oder sonstiges."],
                ] as JSONObjekt,
                "required": ["ziel", "bestand"],
            ])) { a in
                let schluessel = await MainActor.run { !Einstellungen.shared.zugang.anthropic.isEmpty }
                return await pruefen(ziel: a["ziel"] as? String ?? "", bestand: a["bestand"] as? String ?? "", anthropicSchluessel: schluessel)
            }]
    }
}
