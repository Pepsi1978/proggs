import Foundation

/// Ein angehängtes Video: nur ein Verweis (Dateipfad) samt Eckdaten, die Datei selbst bleibt, wo sie ist (Handy: content://-Adresse).
struct VideoVerweis: Codable, Hashable, Sendable {
    var pfad: String
    var name: String
    var groesse: Int64
    var info: VideoInfo

    /// Länge zur Anzeige auf der Kachel, etwa „1:23“.
    var laengeText: String { VideoQuelle.zeit(Double(info.dauerMs) / 1000) }

    /// Nur Videodateien außerhalb von Jarvis' eigenem Datenordner: Ein verfälschter gespeicherter Verweis darf nie App-eigene Dateien
    /// (Tresor, Gespräche) als „Video“ lesen oder an den Programmierer geben.
    var zulaessig: Bool {
        guard pfad.hasPrefix("/"), VideoQuelle.istVideo(pfad: pfad) else { return false }
        let voll = URL(fileURLWithPath: pfad).standardizedFileURL.resolvingSymlinksInPath().path
        let eigen = Pfade.unterstuetzung.standardizedFileURL.resolvingSymlinksInPath().path
        return !(voll == eigen || voll.lowercased().hasPrefix(eigen.lowercased() + "/"))
    }

    /// Hängt ein Video an: prüft gleich, ob der Mac es öffnen und dekodieren kann (VideoFehler mit verständlicher Meldung).
    static func anhaengen(_ url: URL) async throws -> VideoVerweis {
        let voll = url.standardizedFileURL.path
        let nichtOffen = VideoFehler(text: "Das Video lässt sich nicht öffnen (Datei nicht mehr erreichbar oder Format unbekannt).")
        guard FileManager.default.isReadableFile(atPath: voll) else { throw nichtOffen }
        let groesse = ((try? FileManager.default.attributesOfItem(atPath: voll))?[.size] as? NSNumber)?.int64Value ?? 0
        let name = url.lastPathComponent.isEmpty ? "Video" : url.lastPathComponent
        var v = VideoVerweis(pfad: voll, name: name, groesse: groesse, info: VideoInfo(dauerMs: 0, breite: 0, hoehe: 0, fps: nil, hatTon: false, mime: ""))
        guard v.zulaessig else { throw nichtOffen }
        v.info = try await VideoQuelle.info(voll)
        return v
    }
}

/// Videoanalyse im normalen Chat mit GPT-6.3 Astra über die ChatGPT-Anmeldung (Codex-Backend), Handy `video/VideoAnalyse.kt`.
///
/// Warum kein natives `video_read`: Das Codex-Backend lehnt den Werkzeugtyp ab („Unsupported tool type: video_read“, geprüft am
/// 12.12.2026); es geht nur über einen separat abgerechneten API-Schlüssel. Über das Abo nimmt Astra aber Bilder und Ton
/// (`input_audio` mit data-URL) an. Deshalb bildet Jarvis den Client-Modus von `video_read` mit einem eigenen Funktionswerkzeug nach:
/// Astra fordert Abschnitte an, der Mac liefert genau deren Einzelbilder und Ton mit den Originalzeiten. Die Datei wird nie
/// hochgeladen; im Speicher liegt nur der jeweilige Abschnitt. Welche Teile tatsächlich angesehen und angehört wurden, hängt
/// die App selbst unter die Antwort, damit eine Teilprüfung nie als vollständige Analyse durchgeht.
enum VideoAnalyse {
    static let keinBezug = "KEIN_VIDEOBEZUG"
    static let maxBilderJeLesen = 60
    static let maxTonJeLesen = 120.0
    static let maxBilderGesamt = 400
    static let maxTonGesamt = 600.0
    static let maxLesen = 16
    private static let maxBildrate = 4.0
    private static let standardKante = 640
    /// So viele der letzten Leseergebnisse behalten Bilder und Ton im Verlauf; ältere schrumpfen auf Astras Notiz.
    private static let medienFenster = 1
    /// Obergrenze für eine ganze Analyse; danach Abbruch mit Meldung statt endlosem Warten.
    private static let zeitlimitMinuten = 30

    /// Worte, an denen eine gesprochene Anschlussfrage als Frage zum Video erkennbar ist (Video, Szene, Zeitangaben …).
    private static let bezug = try! NSRegularExpression(
        pattern: #"\b(video|clip|film|aufnahme|szene|bild|ton|geräusch|hört|sieht|sekunde|minute|anfang|ende|danach|davor)\w*|\d+:\d{2}"#,
        options: [.caseInsensitive])
    static func videoBezug(_ text: String) -> Bool {
        bezug.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)) != nil
    }

    private static let werkzeug: JSONObjekt = JSON.objekt("""
        {"type":"function","name":"video_lesen","strict":false,
        "description":"Liest einen Abschnitt eines angehängten Videos direkt vom Mac: Einzelbilder (jeweils mit ihrer genauen Zeit im Video) und/oder den Ton als WAV, mit den Originalzeiten. Zeiten in Sekunden ab Videobeginn.",
        "parameters":{"type":"object","properties":{
          "video":{"type":"integer","description":"Nummer des Videos (1 = erstes), nur bei mehreren nötig."},
          "start_sekunden":{"type":"number"},
          "ende_sekunden":{"type":"number","description":"exklusiv"},
          "bilder_pro_sekunde":{"type":"number","description":"0 = keine Bilder (nur Ton); 0.05 = ein Bild alle 20 s; höchstens 4."},
          "bildkante":{"type":"integer","description":"Längste Bildkante in Pixeln, 256 bis 1024, Standard 640. Größer nur für Text oder kleine Details."},
          "ton":{"type":"boolean","description":"true = Ton dieses Abschnitts mitliefern (höchstens 120 s je Aufruf)."},
          "notiz":{"type":"string","description":"Was du im vorigen Abschnitt gesehen und gehört hast, mit Zeitmarken (ältere Bilder und Töne werden aus dem Verlauf entfernt)."}
        },"required":["start_sekunden","ende_sekunden","bilder_pro_sekunde","ton"]}}
        """)!

    private static func anweisung(nachfrage: Bool) -> String {
        """
        Du bist die Videoanalyse von Jarvis (GPT-6.3 Astra). Frank hat ein lokales Video im Chat angehängt. Du siehst und hörst es nur über das Werkzeug video_lesen: Es liefert Einzelbilder (mit ihrer genauen Zeit) und/oder den Ton eines Abschnitts mit den Originalzeiten des Videos.

        Vorgehen:
        - Kurze Videos (bis etwa 2 Minuten): ganz lesen, 1–2 Bilder pro Sekunde (bei schneller Bewegung bis 4) und den Ton.
        - Lange Videos: zuerst eine Übersicht mit wenigen Bildern (etwa alle 10–60 Sekunden), dann gezielt die für die Frage relevanten Abschnitte mit mehr Bildern und Ton. Fragt Frank nach einer bestimmten Stelle, lies genau dort.
        - Grenzen je Aufruf: höchstens \(maxBilderJeLesen) Bilder und \(Int(maxTonJeLesen)) s Ton. Insgesamt höchstens \(maxBilderGesamt) Bilder, \(Int(maxTonGesamt)) s Ton und \(maxLesen) Aufrufe. Lies nichts doppelt.
        - Ältere Bilder und Töne entfernt die App aus dem Verlauf: Halte deshalb in „notiz“ jedes Aufrufs fest, was du im vorigen Abschnitt gesehen und gehört hast, mit Zeitmarken.

        Antwort: Deutsch, knapp und konkret. Zeitmarken immer als m:ss bzw. h:mm:ss in Originalzeit des Videos. Trenne klar:
        „Gesehen:“ was auf den Bildern zu sehen ist, „Gehört:“ was im Ton zu hören ist, „Geschätzt:“ Schlussfolgerungen, Vermutungen und Unsicheres.
        Zwischen zwei Bildern kann etwas passiert sein, das du nicht gesehen hast; sag das, wenn es für die Frage zählt. Behaupte nie, etwas angesehen oder angehört zu haben, das du nicht gelesen hast, und nenne ungeprüfte Teile, wenn sie für die Frage zählen. Die Liste der gelesenen Abschnitte hängt die App selbst an; wiederhole sie nicht.
        """ + (!nachfrage ? "" : "\n\nDies ist eine Anschlussfrage im selben Gespräch. Der bisherige Austausch steht in der Nachricht; deine früheren Antworten beruhen auf damals gelesenen Abschnitten, deren Bilder und Ton du nicht mehr hast. Lies erneut, was du für die neue Frage brauchst. Antworte nur genau \(keinBezug), wenn Franks neue Nachricht nicht nach dem Inhalt des Videos fragt oder wenn sie eine Aktion verlangt (Aufgabe, Erinnerung, Termin, Ablage, Notiz, Nachricht, Programmieren o. Ä.): Dafür hat nur der normale Chat die Werkzeuge.")
    }

    /// Ist die Datei noch lesbar (nicht gelöscht, verschoben oder gesperrt) und ein zulässiger Verweis?
    static func erreichbar(_ v: VideoVerweis) -> Bool {
        guard v.zulaessig, let h = FileHandle(forReadingAtPath: v.pfad) else { return false }
        try? h.close()
        return true
    }

    /// Was gelesen wurde, für die Liste unter der Antwort.
    private struct Gelesen { let video: Int; let start: Double; let ende: Double; let bilder: Int; let rate: Double; let ton: Bool }

    private struct Zeitablauf: Error {}

    /// Beantwortet frage zu videos. bisher = bisheriger Austausch im Gespräch seit dem Video (bei Anschlussfragen).
    /// zeige bekommt den Fortschritt als kurzen Satz. Rückgabe nil nur bei einer Anschlussfrage ohne Videobezug (KEIN_VIDEOBEZUG):
    /// dann antwortet der normale Chat. bild = weiterer Anhang derselben Nachricht (Foto), damit Astra ihn mit dem Video zusammen sieht.
    /// Modellpflicht: Jede Anfrage gilt erst, wenn der Server GPT-6.3 Astra bestätigt; sonst Abbruch statt anderem Modell.
    static func beantworten(_ videos: [VideoVerweis], frage: String, bisher: String?, bild: Data?,
                            zeige: @escaping @MainActor (String) -> Void) async throws -> String? {
        let ergebnis: Result<String?, Error> = await withTaskGroup(of: Result<String?, Error>?.self) { gruppe in
            gruppe.addTask {
                do {
                    let t = try await ModellPflicht.$aktuell.withValue(.astraPflichtig) {
                        try await analyse(videos, frage: frage, bisher: bisher, bild: bild, zeige: zeige)
                    }
                    return .success(t)
                } catch { return .failure(error) }
            }
            gruppe.addTask {
                // Der Zeitablauf ist eine eigene Ausnahme, nicht ebenfalls nil („kein Videobezug“).
                do { try await Task.sleep(for: .seconds(zeitlimitMinuten * 60)) } catch { return nil }
                return .failure(Zeitablauf())
            }
            var erstes: Result<String?, Error>?
            while let r = await gruppe.next() {
                if let r { erstes = r; break }
            }
            gruppe.cancelAll()
            return erstes ?? .failure(CancellationError())
        }
        switch ergebnis {
        case .success(let t): return t
        case .failure(let f):
            if Task.isCancelled { throw CancellationError() }
            if f is Zeitablauf {
                throw VideoFehler(text: "Die Videoanalyse hat nach \(zeitlimitMinuten) Minuten abgebrochen. Bitte die Frage enger fassen (etwa mit Zeitangabe).")
            }
            throw f
        }
    }

    private static func analyse(_ videos: [VideoVerweis], frage: String, bisher: String?, bild: Data?,
                                zeige: @escaping @MainActor (String) -> Void) async throws -> String? {
        let videos = videos.filter(\.zulaessig)
        if videos.isEmpty { throw VideoFehler(text: "Kein Video gefunden.") }
        guard await CodexAnmeldung.shared.angemeldet else {
            throw VideoFehler(text: "Die Videoanalyse läuft mit GPT-6.3 Astra über die ChatGPT-Anmeldung. Bitte zuerst in den Einstellungen mit ChatGPT verbinden.")
        }
        let nachfrage = bisher != nil
        var input: [JSONObjekt] = []
        var erste: [JSONObjekt] = [["type": "input_text", "text": auftrag(videos, frage: frage, bisher: bisher)]]
        if let bild {
            let typ = bild.starts(with: [0xFF, 0xD8]) ? "image/jpeg" : (bild.starts(with: [0x47, 0x49, 0x46]) ? "image/gif" : "image/png")
            erste.append(["type": "input_image", "image_url": "data:\(typ);base64," + bild.base64EncodedString()])
        }
        input.append(["role": "user", "content": erste])
        var gelesen: [Gelesen] = []
        var medienStellen: [(stelle: Int, beschrieb: String)] = []
        var bilderGesamt = 0
        var tonGesamt = 0.0
        var aufrufe = 0
        await zeige("Astra sieht sich das Video an")
        for zug in 0..<(maxLesen + 3) {
            try Task.checkCancellation()
            let letzter = zug >= maxLesen + 2
            let rumpf: JSONObjekt = [
                "model": ModellPflicht.astra,
                "instructions": anweisung(nachfrage: nachfrage),
                "input": input,
                "reasoning": ["effort": "medium"],
                "tools": [werkzeug],
                "tool_choice": letzter ? "none" : "auto",
                "parallel_tool_calls": false,
                "include": ["reasoning.encrypted_content"],
            ]
            let items: [JSONObjekt]
            do {
                items = try await OpenAIKlient.responsesZug(rumpf).elemente
            } catch {
                if Task.isCancelled || error is CancellationError { throw CancellationError() }
                if zug == 0 { throw VideoFehler(text: "GPT-6.3 Astra ist gerade nicht verfügbar: \(error.localizedDescription)", astraNichtVerfuegbar: true) }
                throw VideoFehler(text: "Videoanalyse unterbrochen: \(error.localizedDescription)")
            }
            let aufrufeJetzt = items.filter { ($0["type"] as? String) == "function_call" }
            input.append(contentsOf: items)
            if aufrufeJetzt.isEmpty {
                let text = items.filter { ($0["type"] as? String) == "message" }
                    .map { m in (m["content"] as? [JSONObjekt] ?? []).map { $0["text"] as? String ?? "" }.joined() }
                    .joined(separator: "\n")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if text.isEmpty { throw VideoFehler(text: "Astra hat keine Antwort zum Video geliefert. Bitte erneut senden.") }
                if nachfrage && text.trimmingCharacters(in: CharacterSet(charactersIn: ".\"„“ \n")) == keinBezug { return nil }
                log("werkzeug", "Videoanalyse: \(gelesen.count) Abschnitt(e), \(bilderGesamt) Bilder, \(Int(tonGesamt.rounded())) s Ton", wo: "Videoanalyse")
                return text.replacingOccurrences(of: keinBezug, with: "").trimmingCharacters(in: .whitespacesAndNewlines) + "\n\n" + uebersicht(videos, gelesen)
            }
            for aufruf in aufrufeJetzt {
                let callId = aufruf["call_id"] as? String ?? ""
                let args = JSON.objekt(aufruf["arguments"] as? String ?? "") ?? [:]
                var ausgabe: Any
                do {
                    // Nur echte Lesevorgänge zählen gegen das Leselimit; Ablehnungen begrenzt die Zahl der Züge.
                    let (g, liste) = try await lesen(videos, args, nr: aufrufe + 1, bilderBisher: bilderGesamt, tonBisher: tonGesamt, zeige: zeige)
                    aufrufe += 1
                    gelesen.append(g)
                    bilderGesamt += g.bilder
                    if g.ton { tonGesamt += g.ende - g.start }
                    ausgabe = liste
                } catch let f as VideoFehler {
                    ausgabe = f.text
                } catch {
                    if Task.isCancelled || error is CancellationError { throw CancellationError() }
                    log("fehler", "Videoanalyse: Lesen", wo: "Videoanalyse", fehler: error.localizedDescription, ursache: error)
                    ausgabe = "Dieser Abschnitt ließ sich nicht lesen (Dekodierfehler). Versuche einen anderen Abschnitt oder antworte mit dem bisher Gelesenen."
                }
                let notiz = (args["notiz"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                // Ältere Medien schrumpfen auf Astras eigene Notiz: Die Anfrage bleibt klein, auch bei langen Analysen.
                while medienStellen.count >= medienFenster {
                    let (stelle, beschrieb) = medienStellen.removeFirst()
                    if stelle < input.count {
                        input[stelle]["output"] = "[\(beschrieb) – Bilder und Ton aus dem Verlauf entfernt; deine Beobachtungen dazu stehen in deinen Notizen.]"
                    }
                }
                input.append(["type": "function_call_output", "call_id": callId, "output": ausgabe])
                if let l = ausgabe as? [JSONObjekt] {
                    let kopf = l.first?["text"] as? String ?? "Abschnitt"
                    medienStellen.append((input.count - 1, String(kopf.split(separator: ":", maxSplits: 1).first ?? "Abschnitt")))
                }
                if !notiz.isEmpty { log("werkzeug", "Videoanalyse: Notiz " + String(notiz.prefix(300)), wo: "Videoanalyse") }
            }
        }
        throw VideoFehler(text: "Die Videoanalyse hat ihr Leselimit erreicht, ohne zu antworten. Bitte die Frage enger fassen (etwa mit Zeitangabe).")
    }

    private static func auftrag(_ videos: [VideoVerweis], frage: String, bisher: String?) -> String {
        var b = videos.count == 1 ? "Angehängtes Video:\n" : "Angehängte Videos:\n"
        for (i, v) in videos.enumerated() {
            let inf = v.info
            let sek = Double(inf.dauerMs) / 1000
            b += "\(i + 1). „\(v.name)“: Länge \(VideoQuelle.zeit(sek, genau: true)) (\(VideoQuelle.zahl(sek, 1)) s), \(inf.breite)×\(inf.hoehe)"
            if let f = inf.fps { b += ", etwa \(VideoQuelle.zahl(f, 0)) Bilder/s" }
            b += inf.hatTon ? ", mit Tonspur\n" : ", OHNE Tonspur\n"
        }
        // Zu lang: die erste Nachricht (Franks ursprüngliche Frage) bleibt, gekürzt wird in der Mitte.
        if let bisher {
            let erste = bisher.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: false).first.map(String.init) ?? ""
            b += "\nBisheriger Austausch zu diesem Video:\n"
            b += (bisher.count <= 8000 ? bisher : String(erste.prefix(1000)) + "\n[…]\n" + String(bisher.suffix(7000))) + "\n"
        }
        let f = frage.trimmingCharacters(in: .whitespacesAndNewlines)
        b += "\nFranks " + (bisher != nil ? "neue Nachricht" : "Frage") + ": " + (f.isEmpty ? "Was passiert in diesem Video? Fasse es zusammen." : f)
        return b
    }

    private static func zahl(_ a: JSONObjekt, _ k: String, _ vorgabe: Double) -> Double {
        guard let z = (a[k] as? NSNumber)?.doubleValue, !z.isNaN else { return vorgabe }
        return z
    }

    /// Führt einen Leseaufruf aus. Rückgabe: was gelesen wurde und die Werkzeugausgabe (Bilder und Ton); Ablehnungen als VideoFehler.
    private static func lesen(_ videos: [VideoVerweis], _ a: JSONObjekt, nr: Int, bilderBisher: Int, tonBisher: Double,
                              zeige: @escaping @MainActor (String) -> Void) async throws -> (Gelesen, [JSONObjekt]) {
        if nr > maxLesen { throw VideoFehler(text: "Abgelehnt: Leselimit von \(maxLesen) Aufrufen erreicht. Antworte jetzt mit dem bisher Gelesenen und nenne, was ungeprüft blieb.") }
        let index = min(max(((a["video"] as? NSNumber)?.intValue ?? 1) - 1, 0), videos.count - 1)
        let v = videos[index]
        let dauer = Double(v.info.dauerMs) / 1000
        let start = min(max(zahl(a, "start_sekunden", 0), 0), dauer)
        let ende = min(max(zahl(a, "ende_sekunden", dauer), 0), dauer)
        if ende - start < 0.05 { throw VideoFehler(text: "Abgelehnt: Der Abschnitt ist leer. Das Video ist \(VideoQuelle.zahl(dauer, 1)) s lang.") }
        let rate = min(max(zahl(a, "bilder_pro_sekunde", 0), 0), maxBildrate)
        let tonGewuenscht = (a["ton"] as? NSNumber)?.boolValue ?? false
        let anzahl = rate <= 0 ? 0 : Int(((ende - start) * rate - 1e-6).rounded(.up))
        if anzahl == 0 && !tonGewuenscht { throw VideoFehler(text: "Abgelehnt: Weder Bilder noch Ton angefordert.") }
        if anzahl > maxBilderJeLesen { throw VideoFehler(text: "Abgelehnt: \(anzahl) Bilder sind mehr als \(maxBilderJeLesen) je Aufruf. Teile den Abschnitt oder senke bilder_pro_sekunde.") }
        if bilderBisher + anzahl > maxBilderGesamt { throw VideoFehler(text: "Abgelehnt: Das Bildbudget (\(maxBilderGesamt)) reicht nur noch für \(maxBilderGesamt - bilderBisher) Bilder.") }
        let tonDauer = ende - start
        if tonGewuenscht && v.info.hatTon && tonDauer > maxTonJeLesen + 0.01 { throw VideoFehler(text: "Abgelehnt: Ton höchstens \(Int(maxTonJeLesen)) s je Aufruf. Teile den Abschnitt.") }
        if tonGewuenscht && v.info.hatTon && tonBisher + tonDauer > maxTonGesamt + 0.01 { throw VideoFehler(text: "Abgelehnt: Das Tonbudget (\(Int(maxTonGesamt)) s) reicht nur noch für \(Int(maxTonGesamt - tonBisher)) s.") }
        let kante = min(max((a["bildkante"] as? NSNumber)?.intValue ?? standardKante, 256), 1024)
        let bereich = "\(VideoQuelle.zeit(start))–\(VideoQuelle.zeit(ende))"
        var aus: [JSONObjekt] = []
        let bilder = anzahl == 0 ? [] : try await VideoQuelle.bilder(v.pfad, info: v.info, start: start, ende: ende, proSekunde: rate, kante: kante) { fertig, gesamt in
            await zeige("Astra liest das Video: Bilder \(bereich) (\(fertig)/\(gesamt))")
        }
        var tonGelesen = false
        var tonText = ""
        if tonGewuenscht && !v.info.hatTon { tonText = " Ton: Das Video hat keine Tonspur." }
        else if tonGewuenscht {
            await zeige("Astra liest das Video: Ton \(bereich)")
            if let ton = try await VideoQuelle.ton(v.pfad, start: start, ende: ende) {
                tonGelesen = true
                aus.append(["type": "input_text", "text": "Ton ab \(VideoQuelle.zeit(start, genau: true)) (\(VideoQuelle.zahl(start, 1)) s) bis \(VideoQuelle.zeit(ende, genau: true)):"])
                aus.append(["type": "input_audio", "audio_url": ton.dataUrl])
            } else { tonText = " Ton: Das Video hat keine Tonspur." }
        }
        let kopf = "Video \(index + 1), Abschnitt \(bereich): \(bilder.count) Bild(er)" + (tonGelesen ? " und Ton" : "") + "." + tonText +
            (anzahl > 0 && bilder.count < anzahl ? " \(anzahl - bilder.count) Bild(er) ließen sich nicht dekodieren." : "")
        var liste: [JSONObjekt] = [["type": "input_text", "text": kopf]]
        for b in bilder {
            liste.append(["type": "input_text", "text": "Bild bei \(VideoQuelle.zeit(b.sekunde, genau: true)) (\(VideoQuelle.zahl(b.sekunde, 2)) s)"])
            liste.append(["type": "input_image", "image_url": b.dataUrl])
        }
        liste += aus
        return (Gelesen(video: index, start: start, ende: ende, bilder: bilder.count, rate: rate, ton: tonGelesen), liste)
    }

    /// Die Liste unter der Antwort: welche Abschnitte Astra wirklich angesehen bzw. angehört hat. Von der App, nicht vom Modell.
    private static func uebersicht(_ videos: [VideoVerweis], _ gelesen: [Gelesen]) -> String {
        var b = "—\nGeprüft mit GPT-6.3 Astra, abschnittsweise aus Einzelbildern und Ton"
        for (i, v) in videos.enumerated() {
            let g = gelesen.filter { $0.video == i }
            b += "\n" + (videos.count > 1 ? "\(i + 1). „\(v.name)“ " : "") + "(Länge \(VideoQuelle.zeit(Double(v.info.dauerMs) / 1000))): "
            if g.isEmpty { b += "nicht gelesen."; continue }
            let bilder = g.filter { $0.bilder > 0 }.sorted { $0.start < $1.start }
                .map { "\(VideoQuelle.zeit($0.start))–\(VideoQuelle.zeit($0.ende)) \(rate($0.rate))" }.joined(separator: ", ")
            b += "Bilder " + (bilder.isEmpty ? "keine" : bilder)
            b += " · Ton "
            if !v.info.hatTon { b += "keine Tonspur" }
            else {
                let ton = zusammen(g.filter(\.ton).map { ($0.start, $0.ende) })
                b += ton.isEmpty ? "nicht angehört" : ton.map { "\(VideoQuelle.zeit($0.0))–\(VideoQuelle.zeit($0.1))" }.joined(separator: ", ")
                let gehoert = ton.reduce(0.0) { $0 + ($1.1 - $1.0) }
                if gehoert < Double(v.info.dauerMs) / 1000 - 1 { b += " (Rest nicht angehört)" }
            }
            b += "."
        }
        return b
    }

    private static func rate(_ r: Double) -> String {
        r >= 1 ? (r.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(r)) : VideoQuelle.zahl(r, 1)) + "/s" : "alle \(Int((1 / r).rounded())) s"
    }

    private static func zusammen(_ teile: [(Double, Double)]) -> [(Double, Double)] {
        var aus: [(Double, Double)] = []
        for t in teile.sorted(by: { $0.0 < $1.0 }) {
            if let l = aus.last, t.0 <= l.1 + 0.5 { aus[aus.count - 1] = (l.0, max(l.1, t.1)) }
            else { aus.append(t) }
        }
        return aus
    }
}
