import Foundation

struct Veraenderung: Identifiable, Equatable {
    enum Reiter: String, CaseIterable, Identifiable { case aktuell = "Aktuell", offen = "Offen", erledigt = "Erledigt"; var id: String { rawValue } }
    let id, titel, seit, beschreibung: String
    let reiter: Reiter
}

struct EntscheidungEintrag: Identifiable, Equatable { let id, satz, reiter, datum, begruendung: String }

struct MentalReiter: Identifiable, Equatable { let id: Int64; let name: String }
struct MentalSatz: Identifiable, Equatable { let id: Int64; let text: String; let wiederholungen: Int; let reiter: Int64 }

/// Die Tools des Handys am Mac (Atemprofile, mentale Sätze, Veränderungen, Entscheidungen). Maßgeblich ist der Bestand am Handy: Gelesen und geändert wird über
/// dieselben Werkzeuge, die auch die Sprache nutzt; der Mac hält nur den zuletzt gezeigten Stand im Speicher.
@MainActor @Observable
final class HandyTools {
    static let shared = HandyTools()
    private(set) var profile: [AtemProfil]?
    private(set) var mentalReiter: [MentalReiter] = []
    private(set) var mentalSaetze: [MentalSatz]?
    /// Einstellungen der Mentalität: gelten hier sofort und gehen über `stelle` ans Handy.
    var mentalPause = 5
    var mentalLautstaerke = 50
    var mentalSleep = false
    var mentalSleepMinuten = 30
    /// Wann Atemprofile und Sätze zuletzt vom Handy kamen.
    private(set) var datenStand = Date.distantPast
    private(set) var veraenderungen: [Veraenderung]?
    private(set) var reiter: [String] = []
    private(set) var entscheidungen: [EntscheidungEintrag]?
    private(set) var fehler = ""
    private(set) var arbeitet = false
    /// Ergebnis der letzten Änderung in einem Satz und das Werkzeug dazu: Ein spät fertiges Speichern gehört nicht auf die Seite eines anderen Tools.
    private(set) var meldung = ""
    private(set) var meldungSchlecht = false
    private(set) var meldungVon = ""
    func melde(_ text: String, schlecht: Bool = false, von: String = "") { meldung = text; meldungSchlecht = schlecht; meldungVon = von }

    /// Atemprofile und mentale Sätze samt Einstellungen, vollständig in einem Abruf.
    func ladeDaten(sekunden: Double = 30) async {
        let r = await McpKlient.shared.rufe("rechner_tools", [:], sekunden: sekunden)
        guard !r.fehler else {
            fehler = r.text.contains("gibt es nicht") ? "Bitte Jarvis am Handy aktualisieren: Diese Fassung liefert Atemübungen und Mentalität noch nicht an den Mac." : Self.unerreichbar
            return
        }
        // Zuerst der Text: Die Kennungen der Sätze sind 63 Bit lang; in der Struktur könnte sie eine Station unterwegs runden.
        guard let d = (try? JSONSerialization.jsonObject(with: Data(Self.ohneAnhang(r.text).utf8))) as? JSONObjekt ?? r.struktur,
              let atem = d["atem"] as? [JSONObjekt], let m = d["mentalitaet"] as? JSONObjekt, let reiter = m["reiter"] as? [JSONObjekt], let saetze = m["saetze"] as? [JSONObjekt] else {
            fehler = "Das Handy hat Atemübungen und Mentalität in unbekannter Form geliefert."; return
        }
        func lang(_ w: Any?) -> Int64? { (w as? NSNumber)?.int64Value }
        fehler = ""; datenStand = Date()
        profile = atem.compactMap(AtemProfil.init)
        mentalReiter = reiter.compactMap { o in lang(o["id"]).flatMap { id in (o["name"] as? String).map { MentalReiter(id: id, name: $0) } } }
        mentalSaetze = saetze.compactMap { o in
            guard let id = lang(o["id"]), let text = o["text"] as? String, let reiter = lang(o["reiter"]) else { return nil }
            return MentalSatz(id: id, text: text, wiederholungen: min(max(o["wiederholungen"] as? Int ?? 1, 1), 10), reiter: reiter)
        }
        // Eine gerade hier verstellte Einstellung ist jünger als diese Antwort.
        guard unterwegs.isEmpty else { return }
        mentalPause = m["pause_sekunden"] as? Int ?? mentalPause
        mentalLautstaerke = m["lautstaerke"] as? Int ?? mentalLautstaerke
        mentalSleep = m["sleep_timer"] as? Bool ?? mentalSleep
        mentalSleepMinuten = m["sleep_minuten"] as? Int ?? mentalSleepMinuten
    }

    @ObservationIgnored private var unterwegs: [String: Task<Void, Never>] = [:]
    /// Schreibt eine Einstellung ans Handy, sobald der Regler kurz ruht.
    func stelle(_ kennung: String, _ wert: String) {
        unterwegs[kennung]?.cancel()
        unterwegs[kennung] = Task {
            try? await Task.sleep(for: .milliseconds(600))
            guard !Task.isCancelled else { return }
            let r = await McpKlient.shared.rufe("einstellungen", ["aktion": "aendern", "kennung": kennung, "wert": wert], sekunden: 30)
            guard !Task.isCancelled else { return }
            unterwegs[kennung] = nil
            if r.fehler { melde("Die Einstellung ist nicht am Handy angekommen und gilt nur, bis neu geladen wird.", schlecht: true, von: "mentalitaet") }
        }
    }

    func ladeVeraenderungen() async {
        guard let t = await lies("veraenderungen_lesen", ["erledigte": true]) else { return }
        guard let o = t.range(of: "\n\nOFFEN ("), let e = t.range(of: "\n\nERLEDIGT:", range: o.upperBound..<t.endIndex) else { fehler = "Das Handy hat die Veränderungen in unbekannter Form geliefert."; return }
        func teil(_ s: Substring, _ r: Veraenderung.Reiter) -> [Veraenderung] {
            s.matches(of: #/(?s)- (.+?) \(seit ([^)]*)\)(?:: (.*?))? \[id (\d+)\]/#).map { .init(id: String($0.4), titel: String($0.1), seit: String($0.2), beschreibung: String($0.3 ?? ""), reiter: r) }
        }
        veraenderungen = teil(t[..<o.lowerBound], .aktuell) + teil(t[o.lowerBound..<e.lowerBound], .offen) + teil(t[e.lowerBound...], .erledigt)
    }

    func ladeEntscheidungen() async {
        guard let t = await lies("entscheidungen_lesen", [:]) else { return }
        guard let kopf = t.split(separator: "\n").first(where: { $0.contains("Reiter: „") }), let ab = kopf.range(of: "Reiter: ") else { fehler = "Das Handy hat die Entscheidungen in unbekannter Form geliefert."; return }
        reiter = kopf[ab.upperBound...].matches(of: #/„(.*?)“(?=, „|\.|$)/#).map { String($0.1) }
        // Satz und Begründung können über viele Zeilen gehen. Ein Satz läuft nie über den Anfang des nächsten Eintrags hinweg, sonst nähme er ein Zitat aus der
        // Begründung davor mit; eine Begründung reicht bis zum nächsten Eintrag.
        let marken = t.matches(of: #/(?ms)^- „((?:(?!\n- „).)*?)“ \[id (\d+), Reiter „([^\n]*?)“, ([^\]\n]*)\] — /#)
        // Lieber nichts zeigen, als einen Eintrag in der Begründung davor zu verstecken.
        guard marken.count == t.matches(of: #/“ \[id \d+, Reiter „/#).count else { fehler = "Das Handy hat die Entscheidungen in unbekannter Form geliefert."; return }
        entscheidungen = marken.enumerated().map { i, m in
            let bis = i + 1 < marken.count ? marken[i + 1].range.lowerBound : t.endIndex
            let rest = t[m.range.upperBound..<bis].trimmingCharacters(in: .whitespacesAndNewlines)
            let satz = String(m.1)
            return .init(id: String(m.2), satz: satz == "(noch ohne Satz)" ? "" : satz, reiter: String(m.3), datum: String(m.4), begruendung: rest.hasPrefix("Begründung: ") ? String(rest.dropFirst(12)) : "")
        }
    }

    private static let unerreichbar = "Das Handy-Jarvis ist gerade nicht erreichbar."
    private func lies(_ werkzeug: String, _ args: JSONObjekt) async -> String? {
        let r = await McpKlient.shared.rufe(werkzeug, args, sekunden: 30)
        guard !r.fehler else { fehler = Self.unerreichbar; return nil }
        fehler = ""
        return Self.ohneAnhang(r.text)
    }

    /// Dieselbe Liste wie `Anhaenge` in JarvisWindows/Sources/Kern/HandyTools.cs.
    private static let anhaenge = ["(Falls in diesem Gespräch", "GESAMTBILD FEHLT", "VORGANG FERTIG", "INZWISCHEN FERTIG", "NEU IN FRANKS APPS", "FRANKS REGELN (", "FRANKS ZIELE (",
                                   "WAS JARVIS ÜBER FRANK WEISS (", "FRANKS PROGRAMMIERREGELN (", "FRANKS ANTWORT-STIL (", "FRANKS ENTSCHEIDUNGEN (", "SYMBIOSE CHATGPT LIVE"]
    /// Das Handy hängt an Ergebnisse Hinweise für Modelle an; in der Oberfläche und in Franks Texten haben sie nichts zu suchen.
    private static func ohneAnhang(_ t: String) -> String {
        var s = t.replacingOccurrences(of: "\r", with: "")
        for marke in anhaenge { if let r = s.range(of: "\n\n" + marke) { s = String(s[..<r.lowerBound]) } }
        return s
    }

    /// Führt eine Änderung am Handy aus und lädt danach neu. Was Frank hier klickt, ist sein Ja: Fragt das Handy vor dem Löschen zurück, geht sein
    /// Code nach der Mindestpause mit (wie beim Verdichten des Gedächtnisses).
    @discardableResult
    func aendere(_ werkzeug: String, _ args: JSONObjekt, danach: () async -> Void) async -> Bool {
        guard !arbeitet else { return false }
        arbeitet = true; melde("")
        defer { arbeitet = false }
        var r = await McpKlient.shared.rufe(werkzeug, args, sekunden: 60)
        if let code = LoeschSchutz.code(in: r.text) {
            try? await Task.sleep(for: .milliseconds(4500))
            var mitJa = args
            mitJa[LoeschSchutz.feld] = code
            r = await McpKlient.shared.rufe(werkzeug, mitJa, sekunden: 60)
        }
        let text = Self.ohneAnhang(r.text)
        let kopf = text.prefix(30).uppercased()
        let schlecht = r.fehler || ["RÜCKFRAGE", "NICHTS", "NOCH NICHTS"].contains { kopf.hasPrefix($0) }
        // Anweisungen an ein Modell („Sag Frank …“) und Kennungen weglassen.
        melde(text.replacing(#/ ?(Bestätige|Sag Frank|Nenne Frank|Frag Frank)\b(?s:.*)/#, with: "").replacing(#/ ?\[(satz_)?id \d+[^\]]*\]/#, with: "").trimmingCharacters(in: .whitespacesAndNewlines), schlecht: schlecht, von: werkzeug)
        await danach()
        return !schlecht
    }
}
