import Foundation

/// Franks Suno-Konto über den offiziellen Suno-MCP, wie SunoFaehigkeit.kt am Handy (1.8.1025). Jarvis bietet ALLE Werkzeuge an, die der
/// Server für dieses Konto meldet (Bibliothek, Suche, Analyse, Downloads, Musik erzeugen und bearbeiten, Credits, Verwaltung), ohne sie fest
/// zu kennen: Das Verzeichnis steht kompakt in den Hinweisen, die Einzelheiten liefert `suno_werkzeuge`, ausgeführt wird über
/// `suno_ausfuehren`. Zwei Werkzeuge statt sechzig halten die Anweisung jedes Gesprächs klein.
///
/// Schutz: Lesen läuft sofort. Alles, was Credits oder das Download-Kontingent verbraucht oder etwas löscht, braucht einen ersten Aufruf
/// (Jarvis nennt Frank Kosten und Credit-Stand) und danach Franks ausdrückliches Ja mit denselben Argumenten. Nur im Gespräch mit Frank,
/// nie im Agentenkanal oder in Helfer-Aufträgen.
enum SunoWerkzeuge {
    static let namen: Set<String> = ["suno_werkzeuge", "suno_ausfuehren"]

    enum Klasse {
        case lesen, aendern, kosten, loeschen
        var wort: String {
            switch self { case .lesen: "lesen"; case .aendern: "ändert"; case .kosten: "kostet"; case .loeschen: "löscht" }
        }
        var schutz: Bool { self == .kosten || self == .loeschen }
    }

    private static let leseWorte: Set<String> = ["list", "get", "search", "find", "read", "retrieve", "fetch", "show", "describe", "lookup", "query", "info", "status",
        "check", "view", "browse", "whoami", "listen", "play", "playback", "details", "detail", "balance", "credits", "credit", "usage", "quota", "me", "profile", "liked"]
    /// Reine Tätigkeitswörter, die Credits kosten können, auch neben einem Leseverb.
    private static let kostenVerben: Set<String> = ["generate", "create", "compose", "make", "extend", "remix", "mashup", "remaster", "replace", "render", "separate", "split",
        "buy", "purchase", "subscribe", "upgrade", "spend", "inspire", "regenerate", "redo", "retry", "continue"]
    /// Wörter, die als Hauptwort auch lesend vorkommen (generation, upload, export, cover, stems …): nur ohne Leseverb kostend.
    private static let kostenSchwach: Set<String> = ["generation", "generations", "upload", "uploads", "export", "exports", "cover", "covers", "stem", "stems", "sample", "persona",
        "voice", "video", "image", "artwork", "midi", "speech", "sound", "sounds", "visual", "visuals"]
    /// Lesende Download-Werkzeuge (Kontingent, Verlauf) verbrauchen nichts; alles andere mit download zählt gegen das Kontingent.
    private static let downloadLesend: Set<String> = ["list", "quota", "remaining", "limit", "limits", "usage", "history", "count", "status"]
    /// Beschreibung spricht vom Verbrauch von Credits oder Kontingent.
    private static let kostenText = try! NSRegularExpression(
        pattern: "(costs?|consumes?|spends?|uses?|charges?|deducts?|requires?)\\b[^.]{0,40}\\b(credits?|download quota|downloads? left)|credits?\\b[^.]{0,20}\\b(cost|per|each|charged|deducted|required)",
        options: [.caseInsensitive])
    /// Verneinte Kostenangaben („uses no credits“, „free of charge“): kein Hinweis auf Verbrauch.
    private static let keineKosten = try! NSRegularExpression(
        pattern: "\\b(no|zero|without( using| spending)?|does not (cost|use|consume)|doesn't (cost|use|consume)|never (costs?|uses?|consumes?))\\b[^.]{0,20}\\bcredits?|free of charge",
        options: [.caseInsensitive])
    private static let loeschWorte: Set<String> = ["delete", "remove", "trash", "destroy", "purge", "unpublish", "clear", "erase"]
    private static let ordnenWorte: Set<String> = ["playlist", "playlists", "workspace", "workspaces", "folder", "folders", "tag", "tags", "like", "likes", "unlike", "favorite",
        "favourite", "rename", "title", "visibility", "pin", "unpin", "move", "reorder", "metadata"]

    /// Wortteile eines Werkzeugnamens (snake_case, Punkte, Bindestriche, camelCase).
    static func woerter(_ name: String) -> [String] {
        let getrennt = name.replacingOccurrences(of: "([a-z0-9])([A-Z])", with: "$1_$2", options: .regularExpression).lowercased()
        return getrennt.split(whereSeparator: { !($0.isASCII && ($0.isLetter || $0.isNumber)) }).map(String.init).filter { $0 != "suno" && $0 != "mcp" }
    }

    /// Sunos eigene Bestätigungsfelder: setzt nie das Modell, sondern Jarvis selbst nach Franks Ja.
    private static let bestaetigungsfelder = ["confirm", "confirmed", "confirmation"]

    /// Ist das Schema-Feld ein Wahrheitswert (auch als Typliste wie ["boolean", "null"])?
    private static func istWahrheitswert(_ feld: JSONObjekt?) -> Bool {
        if let typ = feld?["type"] as? String { return typ == "boolean" }
        return (feld?["type"] as? [Any])?.contains { ($0 as? String) == "boolean" } ?? false
    }

    /// Verlangt das Werkzeug selbst eine Bestätigung (boolesches confirm-Feld)? Dann hält Suno es für heikel.
    private static func mitBestaetigungsfeld(_ t: JSONObjekt) -> Bool {
        guard let felder = (t["inputSchema"] as? JSONObjekt)?["properties"] as? JSONObjekt else { return false }
        return bestaetigungsfelder.contains { istWahrheitswert(felder[$0] as? JSONObjekt) }
    }

    /// Lesend, ändernd, kostend oder löschend: nach Server-Angaben, Bestätigungsfeld, Beschreibung und Wortteilen des Namens.
    /// Was sich nicht sicher einordnen lässt, gilt als kostend und braucht Franks Ja.
    static func klasse(_ t: JSONObjekt) -> Klasse {
        let w = Set(woerter(t["name"] as? String ?? ""))
        let ann = t["annotations"] as? JSONObjekt
        let nurLesen = (ann?["readOnlyHint"] as? Bool) == true
        let zerstoerend = (ann?["destructiveHint"] as? Bool) == true
        let beschreibung = t["description"] as? String ?? ""
        let lesend = !w.isDisjoint(with: leseWorte)
        let bereich = NSRange(beschreibung.startIndex..., in: beschreibung)
        // Lesende Werkzeuge („check your remaining credits“) und verneinte Angaben zählen nicht als Kostenhinweis.
        let beschreibungKostet = !nurLesen && !lesend && kostenText.firstMatch(in: beschreibung, range: bereich) != nil
            && keineKosten.firstMatch(in: beschreibung, range: bereich) == nil
        let bestaetigungsfeld = mitBestaetigungsfeld(t)
        let loescht = !w.isDisjoint(with: loeschWorte)
        let kostet = beschreibungKostet || bestaetigungsfeld || !w.isDisjoint(with: kostenVerben)
            || (!lesend && !w.isDisjoint(with: kostenSchwach))
            || ((w.contains("download") || w.contains("downloads")) && !(lesend && !w.isDisjoint(with: downloadLesend)))
        // Kostet und löscht zugleich („remove_vocals“, delete mit confirm): als löschend fragen, die Rückfrage nennt dann beides.
        if kostet {
            // Eine Playlist oder einen Workspace anlegen kostet nichts, sofern nichts anderes auf Kosten deutet.
            if !beschreibungKostet && !bestaetigungsfeld && !w.isDisjoint(with: ["create", "make"])
                && !w.isDisjoint(with: ["playlist", "playlists", "workspace", "workspaces", "folder", "folders"])
                && w.isDisjoint(with: kostenVerben.subtracting(["create", "make"])) { return loescht ? .loeschen : .aendern }
            return loescht || zerstoerend ? .loeschen : .kosten
        }
        if loescht || zerstoerend { return .loeschen }
        if nurLesen || lesend { return .lesen }
        if !w.isDisjoint(with: ordnenWorte) { return .aendern }
        return .kosten
    }

    static func kurz(_ s: String, _ max: Int) -> String {
        let t = s.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
        return t.count <= max ? t : String(t.prefix(max - 1)).trimmingCharacters(in: .whitespaces) + "…"
    }

    /// Gleiche Argumente unabhängig von der Reihenfolge der Felder.
    static func normiert(_ v: Any?) -> String {
        switch v {
        case let o as JSONObjekt: return "{" + o.keys.sorted().map { JSON.text($0) + ":" + normiert(o[$0]) }.joined(separator: ",") + "}"
        case let a as [Any]: return "[" + a.map { normiert($0) }.joined(separator: ",") + "]"
        case let s as String: return JSON.text(s)
        case let n as NSNumber:
            if CFGetTypeID(n) == CFBooleanGetTypeID() { return n.boolValue ? "true" : "false" }
            let d = n.doubleValue
            return d == d.rounded() && d.isFinite && abs(d) < 9e15 ? String(Int64(d)) : String(d)
        case nil, is NSNull: return "null"
        default: return "\(v!)"
        }
    }

    private static func nichtVerbunden() -> String {
        "Suno ist nicht verbunden. Frank verbindet sein Konto in Jarvis unter Einstellungen → Konten und APIs, Bereich Suno."
    }

    /// Für die feste Anweisung jedes Gesprächs (wie `hinweise` am Handy): das Verzeichnis der Suno-Werkzeuge mit Art.
    static func hinweise() async -> String {
        guard await SunoKonto.shared.verbunden else {
            return "SUNO: Suno ist noch nicht verbunden. Bittet Frank um etwas mit Suno, sag ihm, dass er sein Konto in Jarvis unter Einstellungen → Konten und APIs, Bereich Suno verbindet."
        }
        if await SunoMcp.shared.veraltet() { Task.detached { await SunoMcp.shared.beiBedarfAktualisieren() } }
        var t = "SUNO: Franks Suno-Konto (Musik). Für alles rund um seine Suno-Songs, Playlists, Bibliothek, Songanalyse, Downloads, neue Musik, Credits und sein Konto nutzt du suno_ausfuehren mit dem passenden Suno-Werkzeug. "
        t += "Kennst du die Eingaben eines Werkzeugs nicht genau, lies sie zuerst mit suno_werkzeuge (werkzeug=<name>). "
        t += "[lesen] führst du sofort aus. [ändert] ordnet die Bibliothek ohne Kosten: ausführen, wenn Frank es verlangt. "
        t += "[kostet] verbraucht Credits oder das Download-Kontingent (Free 7 Downloads insgesamt, Pro 20, Premier 60 im Monat; eine Generierung kostet meist 10 Credits für zwei Songs), [löscht] entfernt etwas: "
        t += "Diese rufst du zuerst ohne bestaetigt auf, nennst Frank Kosten und Credit-Stand aus der Antwort, beendest damit deine Antwort und rufst erst nach seinem ausdrücklichen Ja in seiner nächsten Nachricht mit denselben Argumenten und bestaetigt=true auf. "
        t += "Erzeugte Songs brauchen oft etwas Zeit: Meldet Suno einen laufenden Auftrag, frag später mit dem passenden Lese-Werkzeug nach. Links aus Suno gibst du als Link weiter.\n"
        guard let liste = await SunoMcp.shared.liste(), !liste.werkzeuge.isEmpty else {
            return t + "Das Werkzeugangebot ist noch nicht gelesen: rufe suno_werkzeuge mit frisch=true auf."
        }
        t += "Suno-Werkzeuge dieses Kontos:\n"
        for w in liste.werkzeuge {
            let beschr = (w["description"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? (w["title"] as? String ?? "")
            t += "- \(w["name"] as? String ?? "") [\(klasse(w).wort)]: \(kurz(beschr, 170))\n"
        }
        if !liste.anleitung.isEmpty { t += "Hinweise des Suno-Servers: \(kurz(liste.anleitung, 900))\n" }
        return t
    }

    static let alle: [LokalesWerkzeug] = [
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "suno_werkzeuge",
            beschreibung: "Jarvis: Was Franks Suno-Konto über den offiziellen Suno-MCP kann. Ohne werkzeug: alle Suno-Werkzeuge mit Art (lesen, ändert, kostet, löscht) und Beschreibung. " +
                "Mit werkzeug: dessen vollständige Beschreibung und Eingabe-Schema für suno_ausfuehren. frisch=true liest das Angebot neu bei Suno (nach der Anmeldung oder wenn ein Werkzeug fehlt).",
            schema: ["type": "object", "properties": [
                "werkzeug": ["type": "string", "description": "Optional: Name eines Suno-Werkzeugs für dessen Einzelheiten."],
                "frisch": ["type": "boolean", "description": "true = Angebot jetzt neu bei Suno lesen."],
            ] as JSONObjekt, "required": [String]()])) { a in
            if let nein = AstraPflicht.pruefen("Die Arbeit mit Suno") { return nein }
            return await werkzeugeZeigen(a)
        },
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "suno_ausfuehren",
            beschreibung: "Jarvis: Führt ein Werkzeug von Franks Suno-Konto aus (Bibliothek lesen und suchen, Songs und Playlists verwalten, Songs analysieren, herunterladen, " +
                "Musik erzeugen, verlängern, covern, remixen, Stems, Credits und Konto). werkzeug = exakter Name aus der Liste, argumente = Eingaben nach dessen Schema. " +
                "Werkzeuge mit Kosten oder Löschen: erst ohne bestaetigt aufrufen, Frank Kosten und Credit-Stand nennen, nach seinem ausdrücklichen Ja in seiner nächsten Nachricht mit denselben Argumenten und bestaetigt=true.",
            schema: ["type": "object", "properties": [
                "werkzeug": ["type": "string", "description": "Exakter Name des Suno-Werkzeugs."],
                "argumente": ["type": "object", "description": "Eingaben für das Suno-Werkzeug nach seinem Schema; leer, wenn es keine braucht.", "additionalProperties": true] as JSONObjekt,
                "bestaetigt": ["type": "boolean", "description": "Nur bei Werkzeugen mit Kosten oder Löschen: true erst, nachdem Frank nach der Kostenfrage in seiner nächsten Nachricht ausdrücklich Ja gesagt hat."],
            ] as JSONObjekt, "required": ["werkzeug"], "additionalProperties": false])) { a in
            if let nein = AstraPflicht.pruefen("Die Arbeit mit Suno") { return nein }
            return await ausfuehren(a)
        },
    ]

    private static func nurImGespraech() -> WerkzeugErgebnis? {
        AgentenKanal.imLauf ? WerkzeugErgebnis(text: "Suno nutzt Jarvis nur im Gespräch mit Frank, nicht im Agentenkanal oder in Hintergrund-Aufträgen.", fehler: true) : nil
    }

    private static func finde(_ werkzeuge: [JSONObjekt], _ name: String) -> JSONObjekt? {
        werkzeuge.first { ($0["name"] as? String) == name } ?? werkzeuge.first { ($0["name"] as? String)?.caseInsensitiveCompare(name) == .orderedSame }
    }

    private static func werkzeugeZeigen(_ a: JSONObjekt) async -> WerkzeugErgebnis {
        if let g = nurImGespraech() { return g }
        guard await SunoKonto.shared.verbunden else { return WerkzeugErgebnis(text: nichtVerbunden(), fehler: true) }
        let liste: SunoMcp.Liste
        do {
            if (a["frisch"] as? Bool) == true { liste = try await SunoMcp.shared.werkzeugeAktualisieren() }
            else if let l = await SunoMcp.shared.liste() { liste = l }
            else { liste = try await SunoMcp.shared.werkzeugeAktualisieren() }
        } catch { return fehler("Das Suno-Werkzeugangebot ließ sich nicht lesen", error) }
        let gesucht = (a["werkzeug"] as? String ?? "").trimmingCharacters(in: .whitespaces)
        let namen = liste.werkzeuge.map { $0["name"] as? String ?? "" }.joined(separator: ", ")
        if !gesucht.isEmpty {
            guard let t = finde(liste.werkzeuge, gesucht) else { return WerkzeugErgebnis(text: "Suno hat kein Werkzeug „\(gesucht)“. Vorhanden: \(namen).", fehler: true) }
            var s = "\(t["name"] as? String ?? "") [\(klasse(t).wort)]"
            if let titel = t["title"] as? String, !titel.isEmpty { s += " – \(titel)" }
            s += "\n\(t["description"] as? String ?? "")\nEingabe-Schema: \(JSON.text(t["inputSchema"] as? JSONObjekt ?? [:]))"
            if let ann = t["annotations"] as? JSONObjekt { s += "\nServer-Angaben: \(JSON.text(ann))" }
            return WerkzeugErgebnis(text: s)
        }
        var s = "\(liste.werkzeuge.count) Suno-Werkzeuge" + (liste.server.isEmpty ? "" : " (\(liste.server))") + ":\n"
        for t in liste.werkzeuge { s += "- \(t["name"] as? String ?? "") [\(klasse(t).wort)]: \(kurz(t["description"] as? String ?? "", 300))\n" }
        return WerkzeugErgebnis(text: s)
    }

    /// Ausstehende Kosten- und Löschaufrufe: Ein Ja gilt erst nach einem ersten Aufruf mit denselben Argumenten und nur in Franks direkt
    /// nächster Nachricht desselben Gesprächs (`JarvisAgent.franksNachricht`): Das Modell kann sich nicht im selben Zug selbst bestätigen, und
    /// ein „Nein“ oder eine andere Nachricht dazwischen lässt die Vormerkung verfallen. Ohne Nachrichtenkennung läuft nie etwas Kostenpflichtiges.
    private final class Vormerkungen: @unchecked Sendable {
        struct Eintrag { let zeit: Date; let nachricht: JarvisAgent.FranksNachricht }
        private let lock = NSLock()
        private var liste: [String: Eintrag] = [:]
        func mit<T>(_ f: (inout [String: Eintrag]) -> T) -> T { lock.withLock { f(&liste) } }
    }
    private static let ausstehend = Vormerkungen()

    private static func ausfuehren(_ a: JSONObjekt) async -> WerkzeugErgebnis {
        if let g = nurImGespraech() { return g }
        guard await SunoKonto.shared.verbunden else { return WerkzeugErgebnis(text: nichtVerbunden(), fehler: true) }
        let name = (a["werkzeug"] as? String ?? "").trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return WerkzeugErgebnis(text: "Welches Suno-Werkzeug? Gib werkzeug an.", fehler: true) }
        let argumente = a["argumente"] as? JSONObjekt ?? (a["argumente"] as? String).flatMap { JSON.objekt($0) } ?? [:]
        let liste: SunoMcp.Liste
        do {
            if let l = await SunoMcp.shared.liste(), finde(l.werkzeuge, name) != nil { liste = l }
            else { liste = try await SunoMcp.shared.werkzeugeAktualisieren() }
        } catch { return fehler("Das Suno-Werkzeugangebot ließ sich nicht lesen", error) }
        guard let t = finde(liste.werkzeuge, name) else {
            return WerkzeugErgebnis(text: "Suno hat kein Werkzeug „\(name)“. Vorhanden: \(liste.werkzeuge.map { $0["name"] as? String ?? "" }.joined(separator: ", ")).", fehler: true)
        }
        let echterName = t["name"] as? String ?? name
        let k = klasse(t)
        var senden = argumente
        if k.schutz {
            // Anmeldung und Sitzung vorher sicherstellen: Ein Netzfehler hier ist eindeutig (nichts gesendet) und verbraucht Franks Ja nicht.
            if (a["bestaetigt"] as? Bool) == true {
                do { try await SunoMcp.shared.bereit() } catch { return fehler("Suno ist gerade nicht erreichbar, \(echterName) wurde nicht gesendet", error) }
            }
            // Sunos eigene Bestätigungsfelder setzt bei geschützten Werkzeugen nie das Modell: Jarvis setzt sie selbst, und nur nach Franks Ja.
            var ohneBestaetigung = argumente
            for f in bestaetigungsfelder { ohneBestaetigung.removeValue(forKey: f) }
            guard let nachricht = JarvisAgent.franksNachricht else {
                return WerkzeugErgebnis(text: "Nicht ausgeführt: \(echterName) kostet Credits oder löscht etwas und geht nur im Gespräch mit Frank (Chat oder Sprache), nicht im Hintergrund.", fehler: true)
            }
            let schluessel = nachricht.gespraech.uuidString + "|" + echterName + "|" + normiert(ohneBestaetigung)
            let jetzt = Date()
            let bestaetigt = (a["bestaetigt"] as? Bool) == true
            let freigegeben: Bool = ausstehend.mit { l in
                l = l.filter { jetzt.timeIntervalSince($0.value.zeit) <= 20 * 60 }
                let vorgemerkt = l[schluessel]
                let direktDanach = vorgemerkt.map { $0.nachricht.gespraech == nachricht.gespraech && nachricht.nummer == $0.nachricht.nummer + 1 } ?? false
                if !bestaetigt || !direktDanach {
                    // Frage der aktuellen Nachricht zuordnen: Nur Franks nächste Nachricht kann sie bestätigen.
                    if vorgemerkt?.nachricht != nachricht { l[schluessel] = .init(zeit: jetzt, nachricht: nachricht) }
                    return false
                }
                l.removeValue(forKey: schluessel)
                return true
            }
            if !freigegeben {
                var s = "Noch nicht ausgeführt: \(echterName)" + (k == .loeschen ? " löscht oder entfernt etwas in Franks Suno-Konto (kann auch Credits kosten). " : " verbraucht Suno-Credits oder das Download-Kontingent. ")
                s += "Beschreibung: \(kurz(t["description"] as? String ?? "", 400)) "
                if let stand = await kontostand() { s += "Aktueller Stand des Kontos: \(stand) " }
                s += "Frag Frank jetzt in einem Satz, ob du das wirklich tun sollst (mit den Kosten, soweit bekannt), beende damit deine Antwort und ruf erst nach seinem ausdrücklichen Ja in seiner nächsten Nachricht suno_ausfuehren mit denselben Argumenten und bestaetigt=true auf."
                if bestaetigt { s += " (Die Bestätigung gilt noch nicht: Sie muss aus Franks nächster Nachricht nach dieser Rückfrage kommen.)" }
                return WerkzeugErgebnis(text: s)
            }
            // Frank hat ja gesagt: Verlangt das Suno-Werkzeug selbst eine Bestätigung, ist sie damit gegeben (keine zweite Rückfrage).
            // Andere Bestätigungsfelder (Text, Auswahl) behalten den Wert des Modells, sonst fehlte Suno ein Pflichtfeld.
            let felder = (t["inputSchema"] as? JSONObjekt)?["properties"] as? JSONObjekt
            senden = ohneBestaetigung
            for f in bestaetigungsfelder where felder?[f] != nil {
                if istWahrheitswert(felder?[f] as? JSONObjekt) { senden[f] = true } else if let v = argumente[f] { senden[f] = v }
            }
        }
        do {
            let r = try await SunoMcp.shared.aufrufen(echterName, senden)
            let istFehler = (r["isError"] as? Bool) == true
            log("werkzeug", "Suno: \(echterName) (\(k.wort))\(istFehler ? " meldet Fehler" : "")", wo: "Suno")
            return WerkzeugErgebnis(text: ergebnisText(r), fehler: istFehler)
        } catch let e as URLError where k.schutz && e.code != .cancelled {
            // Netzabbruch nach dem Absenden: Suno kann den Auftrag angenommen und Credits abgebucht haben. Nie blind wiederholen.
            log("fehler", "Suno: \(echterName) Verbindung abgebrochen", wo: "Suno", fehler: e.localizedDescription, melden: false, ursache: e)
            return WerkzeugErgebnis(text: "Ergebnis unklar: Die Verbindung zu Suno brach während \(echterName) ab. Suno hat den Auftrag womöglich trotzdem angenommen und Credits verbraucht. " +
                "Nicht wiederholen, sondern zuerst mit einem Lese-Werkzeug (Bibliothek, letzte Songs, Credits) prüfen, ob er angekommen ist, und Frank das so sagen.", fehler: true)
        } catch { return fehler("Suno-Werkzeug \(echterName) gescheitert", error) }
    }

    /// Credit- und Kontingentstand über ein lesendes Konto-Werkzeug ohne Pflichtangaben, falls Suno eins anbietet.
    private static func kontostand() async -> String? {
        let kandidaten = (await SunoMcp.shared.liste()?.werkzeuge ?? []).filter { w in
            klasse(w) == .lesen && (((w["inputSchema"] as? JSONObjekt)?["required"] as? [Any])?.count ?? 0) == 0
        }
        // Erst Credits und Kontingent, dann allgemeine Konto-Werkzeuge.
        guard let name = ["credit", "balance", "quota", "usage", "billing", "subscription", "account"].lazy.compactMap({ stichwort in
            kandidaten.lazy.compactMap { $0["name"] as? String }.first { $0.lowercased().contains(stichwort) && !$0.lowercased().contains("song") }
        }).first else { return nil }
        // Höchstens 15 s: Wer zuerst fertig ist, gewinnt; ein hängender Aufruf läuft im Hintergrund aus, ohne die Kostenfrage aufzuhalten.
        let r: JSONObjekt? = await withCheckedContinuation { (k: CheckedContinuation<JSONObjekt?, Never>) in
            let einmal = SunoEinmal()
            let aufruf = Task { let x = try? await SunoMcp.shared.aufrufen(name, [:]); if einmal.ausloesen() { k.resume(returning: x) } }
            Task { try? await Task.sleep(for: .seconds(15)); if einmal.ausloesen() { aufruf.cancel(); k.resume(returning: nil) } }
        }
        guard let r, (r["isError"] as? Bool) != true else { return nil }
        return kurz(ergebnisText(r), 600)
    }

    /// Das MCP-Ergebnis als Text fürs Modell: Texte, Links, eingebettete Ressourcen, sonst die strukturierte Antwort.
    static func ergebnisText(_ r: JSONObjekt) -> String {
        var teile: [String] = []
        for c in r["content"] as? [JSONObjekt] ?? [] {
            switch c["type"] as? String {
            case "text": if let t = c["text"] as? String, !t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { teile.append(t) }
            case "resource_link":
                let n = (c["name"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? (c["title"] as? String ?? "")
                let mime = (c["mimeType"] as? String).flatMap { $0.isEmpty ? nil : " (\($0))" } ?? ""
                teile.append("Link: \(n) \(c["uri"] as? String ?? "")".trimmingCharacters(in: .whitespaces) + mime)
            case "resource":
                if let res = c["resource"] as? JSONObjekt {
                    let t = res["text"] as? String ?? ""
                    teile.append(t.isEmpty ? "Datei: \(res["uri"] as? String ?? "") (\(res["mimeType"] as? String ?? ""))" : t)
                }
            case "image": teile.append("(Bild \(c["mimeType"] as? String ?? ""), hier nicht angezeigt)")
            case "audio": teile.append("(Audio \(c["mimeType"] as? String ?? ""), hier nicht abspielbar)")
            default: break
            }
        }
        if let struktur = r["structuredContent"] as? JSONObjekt, teile.joined().count < 40 { teile.append(JSON.text(struktur)) }
        var text = teile.joined(separator: "\n")
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            text = (r["isError"] as? Bool) == true ? "Suno meldet einen Fehler ohne Text." : "Suno hat ohne Inhalt geantwortet (erledigt)."
        }
        return text.count > 24_000 ? String(text.prefix(24_000)) + "\n… (gekürzt)" : text
    }

    private static func fehler(_ was: String, _ e: Error) -> WerkzeugErgebnis {
        if let n = e as? SunoKonto.NichtVerbunden { return WerkzeugErgebnis(text: n.errorDescription ?? nichtVerbunden(), fehler: true) }
        log("fehler", "Suno: \(was)", wo: "Suno", fehler: e.localizedDescription, melden: false, ursache: e)
        return WerkzeugErgebnis(text: "\(was): \(e.localizedDescription)", fehler: true)
    }
}
