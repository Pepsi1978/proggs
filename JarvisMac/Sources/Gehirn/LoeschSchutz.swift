import Foundation

/// Löschen per Sprache nur nach Franks ausdrücklichem Ja (Franks Regel vom 19.12.2026, Schutz vor Hörfehlern; wie am Handy ab 1.8.1120/1.8.1121,
/// `Jarvis/app/src/main/java/de/frank/jarvis/faehigkeit/LoeschSchutz.kt`). Sitzt nur dort, wo das Modell Werkzeuge aufruft (`JarvisAgent.fuehreAus`);
/// die Fingerbedienung ruft Ablage, Prompts und Erinnerungen direkt auf und bleibt unberührt.
///
/// - Was der Mac selbst ausführt (Ablage, Prompts und Erinnerungen über den AblageAbgleich, eigene Mac-Werkzeuge), erreicht den Schutz des Handys
///   nie. Dafür gilt hier derselbe Ablauf wie im Gespräch am Handy: Der erste löschende Aufruf führt nie aus und liefert „RÜCKFRAGE NÖTIG“;
///   Franks nächste Nachricht mit ausdrücklichem Ja bestätigt den erneuten Aufruf mit denselben Angaben, ein Nein oder Unklares verwirft ihn.
///   Ein Retry mit verbrauchtem Code löscht nie doppelt.
/// - Handy-Werkzeuge prüft das Handy selbst (Rückfrage mit Code). Den Code lässt der Mac zusätzlich erst in einer späteren Nachricht von Frank und
///   nur nach seinem Ja durch: Das Handy misst beim Plugin nur den Abstand, die Werkzeugschleife hier könnte sich sonst im selben Zug bestätigen.
/// - Kanal- und Helferläufe (`AgentenKanal.imLauf`) und Läufe ohne Nachricht von Frank löschen nie.
enum LoeschSchutz {
    /// Das Feld, mit dem das Modell den Code der Rückfrage zurückgibt (wie am Handy).
    static let feld = "loeschen_bestaetigt"
    /// Am Handy die eigene Bestätigung nach Franks Ja; das Modell setzt es nie, der Mac entfernt es.
    private static let frankHatBestaetigt = "_frank_hat_loeschen_bestaetigt"
    /// Franks Worte der Nachricht, zu der ein Werkzeug gerade läuft (neben `JarvisAgent.franksNachricht`): Sein Ja dort bestätigt.
    @TaskLocal static var franksWorte: String?

    private static let gueltig: TimeInterval = 10 * 60
    private static let wortMuster = try! NSRegularExpression(pattern: "(^|_)(loeschen|entfernen|leeren|verwerfen|vergessen|verdichten)(_|$)")
    private static let nameMuster = try! NSRegularExpression(pattern: "(^|_)(loeschen|vergessen|entfernen|verdichten)(_|$)")
    private static let codeMuster = try! NSRegularExpression(pattern: "loeschen_bestaetigt:? \"([A-Z2-9]{6})\"")
    private static let nein: Set<String> = ["", "nein", "false", "0", "aus", "keine", "nichts"]
    /// Ein Auswahlwert ohne Schema-Angabe zählt in diesen Feldern im Zweifel auch (wie am Handy).
    private static let aktionsfelder: Set<String> = ["aktion", "was", "art", "modus", "befehl"]
    /// Werkzeuge mit eigener Regel statt der allgemeinen Erkennung: `mac_dialog` „vergessen“ verwirft nur eine Dialog-Vormerkung (keine Daten),
    /// Suno fragt selbst nach (Kosten und Löschen, Ja in Franks direkt nächster Nachricht).
    private static let eigeneRegel: [String: @Sendable (JSONObjekt) -> String?] = [
        "mac_dialog": { _ in nil },
        "suno_ausfuehren": { _ in nil },
    ]

    enum Entscheidung {
        /// Ausführen mit diesen Angaben; `code` = bestätigte Löschung am Mac, ihr Ergebnis meldet `nachErgebnis`.
        case frei(JSONObjekt, code: String?)
        /// Nichts ausführen, stattdessen dieses Ergebnis ans Modell.
        case halt(WerkzeugErgebnis)
    }

    private struct Offen { let werkzeug: String; let schluessel: String; let zeit: Date; let nachricht: JarvisAgent.FranksNachricht; let vorschau: String? }
    private struct Verbraucht { let werkzeug: String; let schluessel: String; let zeit: Date; var ergebnis: String? }
    /// Rückfrage des Handys (Code) mit Werkzeug und Angaben, damit der Mac weiß, in welcher Nachricht von Frank sie kam und wofür sie gilt.
    private struct HandyCode { let werkzeug: String; let schluessel: String; let zeit: Date; let nachricht: JarvisAgent.FranksNachricht }

    private final class Speicher: @unchecked Sendable {
        var offen: [String: Offen] = [:]
        var verbraucht: [String: Verbraucht] = [:]
        var handy: [String: HandyCode] = [:]
        private let lock = NSLock()
        func mit<T>(_ f: (Speicher) -> T) -> T {
            lock.withLock {
                let jetzt = Date()
                offen = offen.filter { jetzt.timeIntervalSince($0.value.zeit) <= LoeschSchutz.gueltig }
                verbraucht = verbraucht.filter { jetzt.timeIntervalSince($0.value.zeit) <= LoeschSchutz.gueltig }
                handy = handy.filter { jetzt.timeIntervalSince($0.value.zeit) <= LoeschSchutz.gueltig }
                return f(self)
            }
        }
    }
    private static let speicher = Speicher()

    private static func passt(_ r: NSRegularExpression, _ t: String) -> Bool {
        r.firstMatch(in: t, range: NSRange(t.startIndex..., in: t)) != nil
    }

    // MARK: Erkennung

    /// Löscht dieser Aufruf etwas? Kurze Beschreibung („ablage_loeschen (titel: Einkauf)“) oder nil.
    static func loescht(_ werkzeug: String, _ a: JSONObjekt, schema: JSONObjekt?) -> String? {
        if let regel = eigeneRegel[werkzeug] { return regel(a) }
        if passt(nameMuster, werkzeug) || argumenteLoeschen(a, schema) { return beschreibe(werkzeug, a) }
        return nil
    }

    private static func argumenteLoeschen(_ a: JSONObjekt, _ schema: JSONObjekt?) -> Bool {
        let props = schema?["properties"] as? JSONObjekt
        return a.keys.filter { $0 != feld }.contains { k in
            let wert = a[k]
            let p = props?[k] as? JSONObjekt
            if passt(wortMuster, k) && echt(wert) { return true }
            if let s = wert as? String {
                if let e = p?["enum"] as? [Any], e.contains(where: { ($0 as? String) == s }), passt(wortMuster, s) { return true }
                if p == nil && aktionsfelder.contains(k) && passt(wortMuster, s) { return true }
                return false
            }
            if let o = wert as? JSONObjekt { return argumenteLoeschen(o, p) }
            if let l = wert as? [Any] { return l.contains { ($0 as? JSONObjekt).map { argumenteLoeschen($0, p?["items"] as? JSONObjekt) } ?? false } }
            return false
        }
    }

    private static func echt(_ wert: Any?) -> Bool {
        switch wert {
        case nil, is NSNull: return false
        case let b as Bool: return b
        case let n as NSNumber: return n.doubleValue != 0
        case let l as [Any]: return !l.isEmpty
        case let o as JSONObjekt: return !o.isEmpty
        case let s as String: return !nein.contains(s.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())
        default: return true
        }
    }

    private static func beschreibe(_ werkzeug: String, _ a: JSONObjekt) -> String {
        let angaben = a.keys.sorted().filter { $0 != feld && !$0.hasPrefix("_") }.compactMap { k -> String? in
            let v = a[k]
            let t: String
            if let l = v as? [Any] { t = l.map { "\($0)" }.joined(separator: ", ") } else if let s = v as? String { t = s } else { t = v.map { "\($0)" } ?? "" }
            return t.isEmpty || t.count > 120 ? nil : "\(k): \(t)"
        }.joined(separator: "; ")
        return werkzeug + (angaben.isEmpty ? "" : " (\(angaben))")
    }

    /// Die Angaben ohne Code und ohne eigene Bestätigungen, sortiert: gleich, wenn derselbe Wunsch erneut kommt.
    private static func schluessel(_ a: JSONObjekt) -> String {
        func norm(_ v: Any?) -> String {
            switch v {
            case let o as JSONObjekt:
                return "{" + o.keys.filter { $0 != feld && $0 != "bestaetigt" && $0 != "anzahl" && !$0.hasPrefix("_") }.sorted().map { "\($0)=\(norm(o[$0]))" }.joined(separator: ",") + "}"
            case let l as [Any]: return "[" + l.map { norm($0) }.joined(separator: ",") + "]"
            case let s as String: return s.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            case nil, is NSNull: return "null"
            default: return "\(v!)"
            }
        }
        return norm(a)
    }

    private static let jaAntwort = try! NSRegularExpression(pattern: "(?<!\\p{L})(ja|jawohl|jep|jo|genau|richtig|korrekt|bestätig\\p{L}*|lösch\\p{L}*|weg damit|mach(e)? (es|das|ruhig)|okay|ok|klar|sicher|gerne?|passt|auf jeden fall)(?!\\p{L})", options: [.caseInsensitive])
    /// Strenger als am Handy: Jede Verneinung („Lösch das nicht“, „sicher nicht“, „passt nicht“) gilt nie als Ja.
    private static let neinAntwort = try! NSRegularExpression(pattern: "(?<!\\p{L})(nein|nee|nö|ne|nicht|kein\\p{L}*|keinesfalls|niemals|nie|stopp?|abbrechen|abbruch|warte|halt|behalten|lass (es|das)|vergiss es)(?!\\p{L})", options: [.caseInsensitive])

    /// Franks Antwort auf die Rückfrage: true = ausdrücklich ja, false = nein oder verneint, nil = unklar.
    static func antwort(_ worte: String?) -> Bool? {
        let t = (worte ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty || t.count > 200 { return nil }
        if passt(neinAntwort, t) { return false }
        return passt(jaAntwort, t) ? true : nil
    }

    /// Der Code aus einer Rückfrage („RÜCKFRAGE NÖTIG … loeschen_bestaetigt: "ABC234"“), sonst nil.
    static func code(in text: String) -> String? {
        guard text.hasPrefix("RÜCKFRAGE NÖTIG"), let m = codeMuster.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
              let r = Range(m.range(at: 1), in: text) else { return nil }
        return String(text[r])
    }

    /// Antworten des Schutzes (hier oder am Handy), die nichts ausgeführt haben: zählen nie als erledigt.
    static func istRueckfrage(_ text: String) -> Bool {
        let kopf = text.prefix(40)
        return ["RÜCKFRAGE NÖTIG", "NOCH NICHT", "NICHTS GELÖSCHT", "NICHTS AUSGEFÜHRT", "NICHT GELÖSCHT", "WIEDERHOLUNG ERKANNT"].contains { kopf.hasPrefix($0) }
    }

    // MARK: Prüfung

    /// Eine Rückfrage des Handys, die nicht mehr bestätigt werden darf (Nein, Unklares, nicht die direkt nächste Nachricht): bleibt bis zum Ablauf
    /// gemerkt, damit derselbe Code später nicht doch durchkommt (das Handy selbst nähme ihn noch zehn Minuten an).
    private static func verfallen(_ code: String) {
        speicher.mit { s in
            guard let h = s.handy[code] else { return }
            s.handy[code] = HandyCode(werkzeug: h.werkzeug, schluessel: h.schluessel, zeit: h.zeit,
                                      nachricht: JarvisAgent.FranksNachricht(gespraech: h.nachricht.gespraech, nummer: -1_000_000))
        }
    }


    private static let hintergrund = WerkzeugErgebnis(text: "NICHT GELÖSCHT: Löschen geht nur im Gespräch mit Frank nach seinem ausdrücklichen Ja, nie in einem Hintergrundlauf "
        + "oder im Agentenkanal. Nenne es als Vorschlag.", fehler: true)

    /// Die Prüfung vor jedem Werkzeugaufruf des Modells. `eigen` = der Mac führt das Werkzeug selbst aus (Mac-Werkzeug oder AblageAbgleich).
    static func pruefe(_ werkzeug: String, _ a: JSONObjekt, schema: JSONObjekt?, eigen: Bool) async -> Entscheidung {
        let code = ((a[feld] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let nachricht = AgentenKanal.imLauf ? nil : JarvisAgent.franksNachricht
        let worte = franksWorte
        // Rückfrage des Handys: Das Handy prüft Code und Angaben, der Mac zusätzlich, dass Franks Ja aus seiner direkt nächsten Nachricht kommt.
        // Werkzeuge, die der Mac selbst ausführt, erreicht der Code des Handys nur, wenn er genau für dieses Werkzeug mit diesen Angaben ausgegeben wurde
        // (der AblageAbgleich gab an das Handy ab); sonst gilt der eigene Schutz unten, der fremde Code zählt dort nicht.
        var ohneCode = a
        ohneCode.removeValue(forKey: feld)
        ohneCode.removeValue(forKey: frankHatBestaetigt)
        let handyCode = code.isEmpty ? nil : speicher.mit { $0.handy[code] }
        let handyGilt = handyCode.map { $0.werkzeug == werkzeug && $0.schluessel == schluessel(ohneCode) } ?? false
        if !eigen || handyGilt {
            guard !code.isEmpty else { return .frei(a, code: nil) }
            guard let nachricht else { return .halt(hintergrund) }
            if let h = handyCode {
                if h.nachricht == nachricht {
                    return .halt(WerkzeugErgebnis(text: "NOCH NICHTS GELÖSCHT: Erst Frank fragen und seine Antwort abwarten; ruf das Werkzeug erst nach seinem Ja "
                        + "in seiner nächsten Nachricht wieder auf.", fehler: true))
                }
                if h.nachricht.gespraech != nachricht.gespraech || nachricht.nummer != h.nachricht.nummer + 1 {
                    verfallen(code)
                    return .halt(WerkzeugErgebnis(text: "NICHTS GELÖSCHT, RÜCKFRAGE VERFALLEN: Franks Ja muss in seiner direkt nächsten Nachricht nach der Rückfrage kommen. "
                        + "Ruf das Werkzeug ohne Code erneut auf, frag Frank und warte seine Antwort ab.", fehler: true))
                }
            }
            switch antwort(worte) {
            case false?:
                verfallen(code)
                return .halt(WerkzeugErgebnis(text: "NICHTS GELÖSCHT: Frank hat nicht zugestimmt. Bestätige kurz, dass nichts gelöscht wurde."))
            case nil:
                // Die Rückfrage gilt nur für Franks direkt nächste Nachricht: Unklares lässt sie verfallen, es braucht eine neue.
                verfallen(code)
                return .halt(WerkzeugErgebnis(text: "NOCH NICHTS GELÖSCHT: Franks letzte Antwort war kein eindeutiges Ja. Ruf das Werkzeug ohne Code erneut auf "
                    + "und frag ihn noch einmal kurz und klar. Den Code nie vorlesen.", fehler: true))
            case true?:
                return .frei(a, code: nil)
            }
        }

        let sauber = ohneCode
        guard let was = loescht(werkzeug, sauber, schema: schema) else { return .frei(sauber, code: nil) }
        guard let nachricht else { return .halt(hintergrund) }
        let schluessel = schluessel(sauber)
        // Wiederholung eines schon bestätigten Löschens (Netzabbruch, Retry): nie ein zweites Mal löschen.
        if !code.isEmpty, let v = speicher.mit({ $0.verbraucht[code] }), v.werkzeug == werkzeug, v.schluessel == schluessel {
            return .halt(WerkzeugErgebnis(text: "WIEDERHOLUNG ERKANNT: Dieses Löschen ist mit diesem Code schon ausgeführt, es wird nichts ein zweites Mal gelöscht. "
                + (v.ergebnis.map { "Ergebnis damals: \($0)" } ?? "Es läuft womöglich noch; prüfe das Ergebnis mit dem passenden Lese-Werkzeug.")))
        }
        let vorschau = await vorschau(werkzeug, sauber)
        // Die offene Rückfrage: über den Code oder über Werkzeug und Angaben in diesem Gespräch (der Code reist im Verlauf nicht sicher mit).
        let treffer: (String, Offen)? = speicher.mit { s in
            if !code.isEmpty, let o = s.offen[code], o.werkzeug == werkzeug, o.schluessel == schluessel { return (code, o) }
            return s.offen.first { $0.value.nachricht.gespraech == nachricht.gespraech && $0.value.werkzeug == werkzeug && $0.value.schluessel == schluessel }
                .map { ($0.key, $0.value) }
        }
        guard let treffer else {
            return frage(werkzeug, was: was, schluessel: schluessel, nachricht: nachricht, vorschau: vorschau,
                         vorweg: code.isEmpty ? "" : "Der mitgeschickte Code passt nicht (abgelaufen, schon benutzt oder andere Angaben). ")
        }
        let (k, o) = treffer
        if o.nachricht == nachricht {
            return .halt(WerkzeugErgebnis(text: "NOCH NICHTS GELÖSCHT: Erst Frank fragen und seine Antwort abwarten; ruf das Werkzeug erst nach seinem Ja wieder auf.", fehler: true))
        }
        // Bestätigen kann nur Franks direkt nächste Nachricht nach der Rückfrage; danach verfällt sie und es wird neu gefragt.
        if nachricht.nummer != o.nachricht.nummer + 1 {
            _ = speicher.mit { $0.offen.removeValue(forKey: k) }
            return frage(werkzeug, was: was, schluessel: schluessel, nachricht: nachricht, vorschau: vorschau, vorweg: "Die frühere Rückfrage ist verfallen (Franks Ja kam nicht in seiner direkt nächsten Nachricht). ")
        }
        switch antwort(worte) {
        case false?:
            _ = speicher.mit { $0.offen.removeValue(forKey: k) }
            return .halt(WerkzeugErgebnis(text: "NICHTS GELÖSCHT: Frank hat nicht zugestimmt. Bestätige kurz, dass nichts gelöscht wurde."))
        case nil:
            _ = speicher.mit { $0.offen.removeValue(forKey: k) }
            return frage(werkzeug, was: was, schluessel: schluessel, nachricht: nachricht, vorschau: vorschau, vorweg: "Franks letzte Antwort war kein eindeutiges Ja. ")
        case true?:
            break
        }
        // Hat sich inzwischen geändert, was verloren ginge, fragt Jarvis neu.
        if o.vorschau != nil && vorschau != o.vorschau {
            _ = speicher.mit { $0.offen.removeValue(forKey: k) }
            return frage(werkzeug, was: was, schluessel: schluessel, nachricht: nachricht, vorschau: vorschau, vorweg: "Seit der Rückfrage hat sich geändert, was verloren ginge. ")
        }
        speicher.mit { s in
            s.offen.removeValue(forKey: k)
            s.verbraucht[k] = Verbraucht(werkzeug: werkzeug, schluessel: schluessel, zeit: Date(), ergebnis: nil)
        }
        log("system", "Löschschutz: \(werkzeug) nach Franks Ja freigegeben", wo: "Löschschutz", werkzeug: werkzeug)
        return .frei(sauber, code: k)
    }

    /// Merkt die Rückfrage und liefert den Text dafür ans Modell (Wortlaut wie im Gespräch am Handy).
    private static func frage(_ werkzeug: String, was: String, schluessel: String, nachricht: JarvisAgent.FranksNachricht, vorschau: String?, vorweg: String) -> Entscheidung {
        let zeichen = Array("ABCDEFGHJKLMNPQRSTUVWXYZ23456789")
        let neu = String((0..<6).map { _ in zeichen[Int.random(in: 0..<zeichen.count)] })
        speicher.mit { s in
            // Es gilt immer nur der jüngste offene Wunsch mit denselben Angaben.
            s.offen = s.offen.filter { !($0.value.werkzeug == werkzeug && $0.value.schluessel == schluessel) }
            s.offen[neu] = Offen(werkzeug: werkzeug, schluessel: schluessel, zeit: Date(), nachricht: nachricht, vorschau: vorschau)
        }
        log("system", "Löschschutz: Rückfrage zu \(werkzeug)", wo: "Löschschutz", werkzeug: werkzeug)
        return .halt(WerkzeugErgebnis(text: "RÜCKFRAGE NÖTIG, NICHTS AUSGEFÜHRT. \(vorweg)Das geht nur nach Franks ausdrücklichem Ja (Schutz vor Hörfehlern). "
            + "Frag Frank jetzt kurz und klar, ob er das wirklich will: \(was)." + (vorschau.map { " Betroffen: \($0)." } ?? "")
            + " Sagt Frank in seiner nächsten Nachricht ausdrücklich ja, ruf \(werkzeug) mit genau denselben Angaben erneut auf (der Code ist dann nicht nötig, "
            + "schadet aber nicht: \(feld) \"\(neu)\"). Sagt er nein, etwas anderes oder ist die Antwort unklar: nichts ausführen. Den Code nie vorlesen."))
    }

    /// Was beim Löschen am Mac verloren ginge, für die Rückfrage (nil = nicht bekannt).
    private static func vorschau(_ werkzeug: String, _ a: JSONObjekt) async -> String? {
        await MainActor.run {
            switch werkzeug {
            case "ablage_loeschen", "prompt_speichern": return AblageAbgleich.shared.loeschVorschau(werkzeug, a)
            case "erinnerung_speichern": return ErinnerungWerkzeuge.loeschVorschau(a)
            default: return nil
            }
        }
    }

    /// Nach dem Werkzeug: Ergebnis einer bestätigten Löschung für Wiederholungen merken; eine Rückfrage des Handys samt Code der Nachricht zuordnen.
    /// Gescheitert oder nicht ausgeführt (Fehler, Rückfrage des Handys), gilt der Code nicht als verbraucht: Ein erneuter Wunsch fragt dann neu.
    static func nachErgebnis(_ werkzeug: String, _ args: JSONObjekt, code: String?, _ e: WerkzeugErgebnis) {
        if let code {
            speicher.mit { s in
                if e.fehler || istRueckfrage(e.text) { s.verbraucht.removeValue(forKey: code) } else { s.verbraucht[code]?.ergebnis = String(e.text.prefix(400)) }
            }
        }
        guard let handyCode = LoeschSchutz.code(in: e.text), let nachricht = AgentenKanal.imLauf ? nil : JarvisAgent.franksNachricht else { return }
        var ohneCode = args
        ohneCode.removeValue(forKey: feld)
        ohneCode.removeValue(forKey: frankHatBestaetigt)
        let k = schluessel(ohneCode)
        speicher.mit { $0.handy[handyCode] = HandyCode(werkzeug: werkzeug, schluessel: k, zeit: Date(), nachricht: nachricht) }
    }
}
