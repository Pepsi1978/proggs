import Foundation

/// Zeigt Frank jeden Fehler von Jarvis als sichtbare, stille Mitteilung „Jarvis-Fehler: <Funktion>“ (wie FehlerMelder.kt am Handy
/// ab 1.8.1010): welche Funktion, welcher Fehler, bekannte Ursache, ob eine Rückfallebene gegriffen hat. Gespeist aus `log("fehler", …)`
/// und gezielt aus der Sprachausgabe (auch wenn der Rückfall gelang). Bewusst ohne Ton und ohne Vorlesen: Eine Fehlermeldung erzeugt so nie
/// selbst eine Sprachausgabe. Schutz vor Schleifen und Flut: Das Melden schreibt selbst nie einen Fehler ins Logbuch (nur NSLog);
/// je Funktion, Fehlerart und Ausgang höchstens eine Mitteilung in 30 Minuten; je Stunde höchstens 12, mit eigenem Kontingent für
/// Vorrang-Meldungen (Sprachausgabe), damit häufige andere Fehler sie nicht verdrängen.
@MainActor final class FehlerMelder {
    static let shared = FehlerMelder()
    nonisolated static let sperre: TimeInterval = 30 * 60
    nonisolated static let stunde: TimeInterval = 3600
    nonisolated static let hoechstensJeStunde = 12

    private var zuletzt: [String: Date] = [:]
    private var jeStunde: [Bool: [Date]] = [:]

    /// `funktion`: betroffene Funktion für Menschen („Sprachausgabe“). `fehler`: was passiert ist. `rueckfall`: nil = keine Rückfallebene
    /// beteiligt oder unbekannt, sonst ein Satz, ob und womit sie gegriffen hat. `stimme`: bei der Sprachausgabe der Anbieter der
    /// gescheiterten Stimme. `vorrang`: eigenes Stundenkontingent. Kehrt sofort zurück; gezeigt wird im Hintergrund.
    nonisolated static func melde(_ funktion: String, _ fehler: String, rueckfall: String? = nil, stimme: String? = nil, vorrang: Bool = false) {
        Task { @MainActor in shared.zeigeWennFaellig(funktion, fehler, rueckfall: rueckfall, stimme: stimme, vorrang: vorrang) }
    }

    /// Funktion aus einem Logbuch-Text: der Teil vor dem ersten Doppelpunkt („Diktat: …“ → „Diktat“), sonst der Text selbst.
    nonisolated static func funktion(_ text: String) -> String {
        let kopf = text.range(of: ": ").map { String(text[..<$0.lowerBound]) } ?? text
        return String(kopf.trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
    }

    private func zeigeWennFaellig(_ funktion: String, _ roh: String, rueckfall rueckfallRoh: String?, stimme: String?, vorrang: Bool) {
        // Geschwärzt wie im Logbuch: Mitteilungen bleiben in der Mitteilungszentrale stehen.
        let fehler = Geheimnisse.schwaerzen(roh)
        let rueckfall = rueckfallRoh.map(Geheimnisse.schwaerzen)
        let schluessel = String(funktion.prefix(60)) + "|" + Self.art(fehler) + "|" + Self.art(rueckfall ?? "")
        let jetzt = Date()
        zuletzt = zuletzt.filter { $0.value > jetzt.addingTimeInterval(-Self.sperre) }
        guard zuletzt[schluessel] == nil else { return }
        var liste = (jeStunde[vorrang] ?? []).filter { $0 > jetzt.addingTimeInterval(-Self.stunde) }
        guard liste.count < Self.hoechstensJeStunde else { jeStunde[vorrang] = liste; return }
        liste.append(jetzt)
        jeStunde[vorrang] = liste
        zuletzt[schluessel] = jetzt
        var text = ""
        if let stimme { text += "Stimme: \(stimme)\n" }
        text += "Fehler: \(String(fehler.replacingOccurrences(of: "\n", with: " ").prefix(300)))\n"
        text += "Ursache: \(Self.ursache(fehler))\n"
        text += "Rückfallebene: \(rueckfall ?? "nicht beteiligt oder unbekannt")\n"
        text += "Einzelheiten: Einstellungen → Logbuch."
        let titel = String("Jarvis-Fehler: \(funktion)".prefix(80))
        Task.detached {
            let r = await Shell.mitteilung(titel, text)
            if r.code != 0 { NSLog("JarvisFehlerMelder: Mitteilung nicht möglich: %@", String((r.fehler.isEmpty ? r.ausgabe : r.fehler).prefix(200))) }
        }
        // Art „system“: Das Eintragen der Meldung löst nie eine weitere Meldung aus.
        log("system", "Fehlermeldung angezeigt", ergebnis: "\(funktion) | \(fehler.prefix(120)) | \(rueckfall ?? "-")")
    }

    /// Grobe Fehlerart: ohne lange Zahlen (Kennungen, Zeiten) und Anführungen, damit dieselbe Störung nicht bei jeder Wiederholung neu meldet.
    /// Statuscodes (bis drei Ziffern) bleiben: Ein 401 nach einem 529 ist eine andere Störung.
    nonisolated static func art(_ text: String) -> String {
        let ohneZitate = text.replacingOccurrences(of: #"„[^“]*“|"[^"]*"|'[^']*'"#, with: "…", options: .regularExpression)
        return String(ohneZitate.replacingOccurrences(of: "[0-9]{4,}", with: "#", options: .regularExpression).prefix(60))
    }

    /// Bekannte Ursache in Worten; sonst ein Hinweis aufs Logbuch.
    nonisolated static func ursache(_ fehler: String) -> String {
        let f = fehler.lowercased()
        func hat(_ muster: String) -> Bool { f.range(of: muster, options: .regularExpression) != nil }
        func code(_ c: Int...) -> Bool { c.contains { hat(#"(fehler|code|http|status)\s*:?\s*\#($0)\b"#) || hat(#"\b\#($0)\b(?=\s*\))"#) } }
        // „Kontingent … nicht abrufbar“ ist kein erschöpftes Kontingent: nur mit erschöpft/überschritten.
        let kontingentAus = f.contains("kontingent") && (f.contains("erschöpft") || f.contains("überschritten") || f.contains("aufgebraucht"))
        if f.contains("pausiert") || code(429) || kontingentAus || f.contains("quota") || f.contains("ratenlimit") || f.contains("rate limit") {
            return "Kontingent oder Ratenlimit des Anbieters erschöpft."
        }
        if (f.contains("schlüssel") || f.contains("api key") || f.contains("api_key") || f.contains("apikey")) && (f.contains("fehlt") || f.contains("kein") || f.contains("missing")) {
            return "API-Schlüssel fehlt."
        }
        if code(401, 403) || (f.contains("abgelehnt") && (f.contains("schlüssel") || f.contains("zugang") || f.contains("region"))) || f.contains("invalid api key") {
            return "Der Anbieter hat Schlüssel oder Zugang abgelehnt (Schlüssel, Rechte oder Region prüfen)."
        }
        if f.contains("zeitlimit") || f.contains("timeout") || f.contains("timed out") || f.contains("zeitüberschreitung") || f.contains("nicht rechtzeitig") || f.contains("nicht binnen") {
            return "Zeitüberschreitung: Der Dienst hat nicht rechtzeitig geantwortet."
        }
        if f.contains("nicht erreichbar") || f.contains("offline") || f.contains("keine verbindung") || f.contains("kein netz") || f.contains("no route")
            || f.contains("could not be found") || f.contains("cannot find host") || f.contains("network connection") || f.contains("internetverbindung") {
            return "Keine oder gestörte Netzverbindung."
        }
        if hat(#"(fehler|code|http|status)\s*:?\s*5[0-9][0-9]\b"#) { return "Störung beim Anbieter (Serverfehler)." }
        if (f.contains("stimme") || f.contains("voice")) && (f.contains("unbekannt") || f.contains("nicht verfügbar") || f.contains("not found") || f.contains("invalid")) {
            return "Die gewählte Stimme ist nicht verfügbar oder falsch eingestellt."
        }
        return "Nicht eindeutig; Einzelheiten stehen im Logbuch."
    }
}
