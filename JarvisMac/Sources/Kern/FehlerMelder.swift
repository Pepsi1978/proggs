import Foundation
import UserNotifications

/// Zeigt Frank jeden Fehler von Jarvis als sichtbare, stille Mitteilung „Jarvis-Fehler: <Funktion>“ (wie FehlerMelder.kt am Handy
/// ab 1.8.1010): welche Funktion, welcher Fehler, bekannte Ursache, ob eine Rückfallebene gegriffen hat. Gespeist aus `log("fehler", …)`
/// und gezielt aus der Sprachausgabe (auch wenn der Rückfall gelang). Bewusst ohne Ton und ohne Vorlesen: Eine Fehlermeldung erzeugt so nie
/// selbst eine Sprachausgabe. Schutz vor Schleifen und Flut: Das Melden schreibt selbst nie einen Fehler ins Logbuch (nur NSLog);
/// je Funktion, Fehlerart und Ausgang höchstens eine Mitteilung in 30 Minuten; je Stunde höchstens 12, mit eigenem Kontingent für
/// Vorrang-Meldungen (Sprachausgabe), damit häufige andere Fehler sie nicht verdrängen.
/// Ab 1.0.87 wie am Handy (1.8.1016/1.8.1018): Ein Klick auf die Mitteilung bereitet einen Reparaturauftrag an Opus 5.5 vor (FehlerAuftrag).
/// Dafür erscheint sie über UNUserNotificationCenter; ohne Erlaubnis oder wenn das scheitert, wie bisher per osascript ohne Auftrag.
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
    nonisolated static func melde(_ funktion: String, _ fehler: String, rueckfall: String? = nil, stimme: String? = nil, vorrang: Bool = false, zeit: Date = Date()) {
        // `zeit`: Zeitpunkt des Fehlers, nicht der Anzeige (auch nach der Nachfrist der Netzeinordnung); er steht im Reparaturauftrag.
        Task { @MainActor in shared.zeigeWennFaellig(funktion, fehler, rueckfall: rueckfall, stimme: stimme, vorrang: vorrang, zeit: zeit) }
    }

    /// Funktion aus einem Logbuch-Text: der Teil vor dem ersten Doppelpunkt („Diktat: …“ → „Diktat“), sonst der Text selbst.
    nonisolated static func funktion(_ text: String) -> String {
        let kopf = text.range(of: ": ").map { String(text[..<$0.lowerBound]) } ?? text
        return String(kopf.trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
    }

    private func zeigeWennFaellig(_ funktion: String, _ roh: String, rueckfall rueckfallRoh: String?, stimme: String?, vorrang: Bool, zeit: Date) {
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
        let ursache = Self.ursache(fehler)
        let version = AppInfo.stand.isEmpty || AppInfo.stand.hasPrefix("__") ? AppInfo.version : "\(AppInfo.version) (Stand \(AppInfo.stand))"
        Task.detached {
            // Mit Erlaubnis: Auftrag ablegen und die Mitteilung mit seiner Kennung zeigen; ein Klick bereitet ihn vor.
            if await Self.mitteilungErlaubt() {
                let kennung = UUID().uuidString
                let verlauf = FehlerAuftrag.letzteFehler(funktion, hoechstens: 8)
                let auftrag = FehlerAuftrag.text(FehlerAuftrag.Diagnose(funktion: funktion, fehler: fehler, ursache: ursache, rueckfall: rueckfall, stimme: stimme,
                    zeit: FehlerAuftrag.zeit(zeit), version: version, geraet: FehlerAuftrag.geraet, verlauf: verlauf))
                FehlerAuftrag.ablegen(kennung, auftrag)
                if await Self.zeige(titel, text, kennung: kennung) { return }
                FehlerAuftrag.verbrauchen(kennung)
            }
            let r = await Shell.mitteilung(titel, text)
            if r.code != 0 { NSLog("JarvisFehlerMelder: Mitteilung nicht möglich: %@", String((r.fehler.isEmpty ? r.ausgabe : r.fehler).prefix(200))) }
        }
        // Art „system“: Das Eintragen der Meldung löst nie eine weitere Meldung aus.
        log("system", "Fehlermeldung angezeigt", ergebnis: "\(funktion) | \(fehler.prefix(120)) | \(rueckfall ?? "-")")
    }

    nonisolated static func mitteilungErlaubt() async -> Bool {
        let s = await UNUserNotificationCenter.current().notificationSettings()
        return s.authorizationStatus == .authorized || s.authorizationStatus == .provisional
    }

    /// Still (ohne Ton) über die Mitteilungszentrale; die Kennung führt beim Klick zum abgelegten Reparaturauftrag.
    nonisolated static func zeige(_ titel: String, _ text: String, kennung: String) async -> Bool {
        let inhalt = UNMutableNotificationContent()
        inhalt.title = titel
        inhalt.body = text
        inhalt.threadIdentifier = "jarvis-fehler"
        inhalt.userInfo = [kennungSchluessel: kennung]
        do {
            try await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "jarvis-fehler-\(kennung)", content: inhalt, trigger: nil))
            return true
        } catch {
            NSLog("JarvisFehlerMelder: Mitteilung über die Mitteilungszentrale nicht möglich: %@", error.localizedDescription)
            return false
        }
    }

    nonisolated static let kennungSchluessel = "fehler_auftrag_kennung"

    /// Grobe Fehlerart: ohne lange Zahlen (Kennungen, Zeiten) und Anführungen, damit dieselbe Störung nicht bei jeder Wiederholung neu meldet.
    /// Statuscodes (bis drei Ziffern) bleiben: Ein 401 nach einem 529 ist eine andere Störung.
    nonisolated static func art(_ text: String) -> String {
        let ohneZitate = text.replacingOccurrences(of: #"„[^“]*“|"[^"]*"|'[^']*'"#, with: "…", options: .regularExpression)
        return String(ohneZitate.replacingOccurrences(of: "[0-9]{4,}", with: "#", options: .regularExpression).prefix(60))
    }

    /// Bekannte Ursache in Worten; sonst ein Hinweis aufs Logbuch.
    nonisolated static func ursache(_ fehler: String) -> String {
        let f = fehler.lowercased()
        if f.contains("netzlage: internet zum störungszeitpunkt erreichbar") {
            return "Der Dienst war nicht erreichbar, obwohl das Internet zu diesem Zeitpunkt funktionierte (Störung beim Anbieter oder auf dem Weg dorthin)."
        }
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

/// Empfänger der Mitteilungen von Jarvis: zeigt sie auch, solange Jarvis vorn ist, und führt den Klick auf eine Fehlermitteilung
/// zum Reparaturauftrag (AppSteuerung.fehlerAuftragOeffnen). Wird gleich beim Start gesetzt, damit auch ein Klick, der Jarvis startet, ankommt.
final class MitteilungsEmpfaenger: NSObject, UNUserNotificationCenterDelegate, @unchecked Sendable {
    static let shared = MitteilungsEmpfaenger()

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list]
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        guard response.actionIdentifier == UNNotificationDefaultActionIdentifier,
              let kennung = response.notification.request.content.userInfo[FehlerMelder.kennungSchluessel] as? String else { return }
        await MainActor.run { AppSteuerung.shared.fehlerAuftragOeffnen(kennung) }
    }
}
