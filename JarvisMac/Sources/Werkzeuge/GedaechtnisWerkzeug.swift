import Foundation

/// Die Ansichten „Langzeitgedächtnis“ und „Tools“ per Sprache bedienen. Lesen, Ändern und Löschen selbst bleibt bei den Handy-Werkzeugen langzeitgedaechtnis_* mit ihrem Löschschutz.
enum GedaechtnisWerkzeug {
    static let alle: [LokalesWerkzeug] = [
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "mac_gedaechtnis_ansicht",
            beschreibung: "Mac: öffnet und steuert die Ansicht „Langzeitgedächtnis“ (Gedächtnis-Spektrum mit allen Einträgen aus Cortex) am Bildschirm; ändert keine Daten. "
                + "Beispiele: „Zeig mir mein Langzeitgedächtnis“, „Zeig alles zu 3D-Druck“ → kategorie, „Sortier das nach Menge“ → sortierung, „Zeig wieder alle Einträge“ → zuruecksetzen, "
                + "„Such im Gedächtnis nach Schweden“ → suche, „Mach den Eintrag über Manus Katzen auf“ → eintrag, „Mach die Kategorien größer“ → zoom, „Was hat sich zuletzt geändert?“ → reiter. "
                + "Einträge ändern, einordnen, löschen oder ihren Zeitstrahl erzählen: die Werkzeuge langzeitgedaechtnis_* des Handys.",
            schema: ["type": "object", "required": [] as [String], "properties": [
                "sortierung": ["type": "string", "enum": ["aktualitaet", "menge", "alphabet"], "description": "aktualitaet = neueste zuerst mit der vollständigen Liste"],
                "kategorie": ["type": "string", "description": "Nur diese Kategorie zeigen, auch Unterkategorie („KI/Arbeitsweise“)"],
                "suche": ["type": "string", "description": "Nur Einträge mit allen diesen Wörtern zeigen; leer = Suche leeren"],
                "eintrag": ["type": "string", "description": "Diesen Eintrag öffnen (Titel oder eindeutiger Teil davon)"],
                "reiter": ["type": "string", "enum": ["eintraege", "fragen", "verlauf"], "description": "eintraege, fragen (offene Fragen von Cortex) oder verlauf (zuletzt geändert)"],
                "zoom": ["type": "number", "description": "Größe der Kategorienliste, 1.0 bis 1.35"],
                "zuruecksetzen": ["type": "boolean", "description": "true = wieder alle Einträge, ohne Auswahl und Suche, nach Aktualität"],
            ] as JSONObjekt]), ausfuehren: { a in await ausfuehren(a) }),
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "mac_tools_ansicht",
            beschreibung: "Mac: öffnet den Bereich „Tools“ am Bildschirm, führt Atemübungen am Mac durch und liest dort die mentalen Sätze vor. Sitzt Frank am Mac, ist das der Weg für „Starte die Atemübung Schlaf“ → atem_starten, "
                + "„Pausiere die Atemübung“ → atem_pause, „Mach weiter“ → atem_weiter, „Atemübung beenden“ → atem_beenden (atemuebung startet dagegen am Handy und verwaltet die Profile). "
                + "Mentalität genauso: „Lies mir die Sätze aus Erfolg vor“ → mental_vorlesen, reiter Erfolg; „Lies meine mentalen Sätze zufällig vor“ → mental_vorlesen, reiter Zufall; „Pausiere das Vorlesen“ → mental_pause; "
                + "„Lies weiter“ → mental_weiter; „Hör auf vorzulesen“ → mental_stopp. Nennt Frank keinen Reiter, frag kurz danach. "
                + "„Zeig mir meine Veränderungen“ → oeffnen, tool veraenderungen. Inhalte ändern: die Handy-Werkzeuge veraenderung und entscheidung_*.",
            schema: ["type": "object", "required": ["aktion"], "properties": [
                "aktion": ["type": "string", "enum": ["oeffnen", "atem_starten", "atem_pause", "atem_weiter", "atem_beenden", "mental_vorlesen", "mental_pause", "mental_weiter", "mental_stopp"], "description": "Was geschehen soll"],
                "tool": ["type": "string", "enum": ToolsAnsicht.Tool.allCases.map(\.rawValue), "description": "Nur oeffnen: welches Tool; weglassen = Übersicht"],
                "profil": ["type": "string", "description": "Nur atem_starten: Name des Atemprofils; weglassen = das erste"],
                "reiter": ["type": "string", "description": "Nur mental_vorlesen: Name des Reiters unter Mentalität oder „Zufall“ für alle Sätze in zufälliger Folge"],
            ] as JSONObjekt]), ausfuehren: { a in await tools(a) }),
    ]

    @MainActor private static func tools(_ a: JSONObjekt) async -> WerkzeugErgebnis {
        let atem = AtemUebung.shared, mental = MentalSpieler.shared
        let aktion = a["aktion"] as? String ?? ""
        switch aktion {
        case "oeffnen":
            let t = (a["tool"] as? String).flatMap(ToolsAnsicht.Tool.init(rawValue:))
            ToolsAnsicht.oeffne(t); AppSteuerung.shared.fensterZeigen()
            return WerkzeugErgebnis(text: "„\(t?.titel ?? "Tools")“ steht am Bildschirm.")
        case "atem_starten":
            if HandyTools.shared.profile == nil { await HandyTools.shared.ladeDaten() }
            guard let alle = HandyTools.shared.profile, !alle.isEmpty else { return WerkzeugErgebnis(text: HandyTools.shared.fehler.isEmpty ? "Es gibt keine Atemprofile." : HandyTools.shared.fehler, fehler: true) }
            let name = (a["profil"] as? String ?? "").trimmingCharacters(in: .whitespaces).lowercased()
            let passend = alle.filter { $0.name.lowercased().contains(name) }
            guard let p = name.isEmpty ? alle.first : alle.first(where: { $0.name.lowercased() == name }) ?? (passend.count == 1 ? passend[0] : nil) else {
                return WerkzeugErgebnis(text: "Ein Profil „\(name)“ finde ich nicht eindeutig. Vorhanden: \(alle.map(\.name).joined(separator: ", ")).", fehler: true)
            }
            ToolsAnsicht.oeffne(.atem); AppSteuerung.shared.fensterZeigen()
            // Erst wenn das Sprachgespräch zu Ende ist: Die Übung hielte sonst sofort wieder an.
            Task { @MainActor in
                for _ in 0..<240 where SprachSchleife.shared.zustand != .aus || Stimme.shared.spricht { try? await Task.sleep(for: .milliseconds(500)) }
                atem.starten(p)
            }
            return WerkzeugErgebnis(text: "Atemübung „\(p.name)“ (\(AtemProfil.dauerText(p.dauer))) beginnt am Mac, sobald ihr fertig gesprochen habt. Sag Frank nur ein, zwei Worte.")
        case "atem_pause", "atem_weiter", "atem_beenden":
            guard atem.profil != nil else { return WerkzeugErgebnis(text: "Am Mac läuft gerade keine Atemübung.", fehler: true) }
            if aktion == "atem_pause" { atem.anhalten() } else if aktion == "atem_weiter" { atem.weiter() } else { atem.beenden() }
            return WerkzeugErgebnis(text: aktion == "atem_pause" ? "Atemübung pausiert." : aktion == "atem_weiter" ? "Atemübung läuft gleich weiter." : "Atemübung beendet.")
        case "mental_vorlesen":
            let tools = HandyTools.shared
            if tools.mentalSaetze == nil { await tools.ladeDaten() }
            guard tools.mentalSaetze != nil else { return WerkzeugErgebnis(text: tools.fehler, fehler: true) }
            let name = (a["reiter"] as? String ?? "").trimmingCharacters(in: .whitespaces).lowercased()
            let namen = tools.mentalReiter.map(\.name).joined(separator: ", ")
            guard !name.isEmpty else { return WerkzeugErgebnis(text: "Nichts gestartet: Frag Frank, aus welchem Reiter (vorhanden: \(namen)) oder ob zufällig aus allen.", fehler: true) }
            let genau = tools.mentalReiter.first { $0.name.lowercased() == name }, passend = tools.mentalReiter.filter { $0.name.lowercased().contains(name) }
            let reiter = genau ?? (passend.count == 1 ? passend[0] : nil)
            guard reiter != nil || ["zufall", "zufällig", "alle"].contains(name) else { return WerkzeugErgebnis(text: "Einen Reiter „\(name)“ finde ich nicht eindeutig. Vorhanden: \(namen).", fehler: true) }
            mental.starten(reiter.map { .reiter($0.id) } ?? .zufall)
            guard mental.quelle != nil else { return WerkzeugErgebnis(text: mental.hinweis, fehler: true) }
            ToolsAnsicht.oeffne(.mentalitaet); AppSteuerung.shared.fensterZeigen()
            return WerkzeugErgebnis(text: "Das Vorlesen (\(reiter.map { "Reiter „\($0.name)“" } ?? "alle Sätze zufällig")) beginnt am Mac, sobald ihr fertig gesprochen habt. Sag Frank nur ein, zwei Worte.")
        case "mental_pause", "mental_weiter", "mental_stopp":
            guard mental.quelle != nil else { return WerkzeugErgebnis(text: "Am Mac werden gerade keine mentalen Sätze vorgelesen.", fehler: true) }
            if aktion == "mental_pause" { mental.pause() } else if aktion == "mental_weiter" { mental.weiter() } else { mental.beenden() }
            return WerkzeugErgebnis(text: aktion == "mental_pause" ? "Vorlesen pausiert." : aktion == "mental_weiter" ? "Das Vorlesen geht gleich weiter." : "Vorlesen beendet.")
        default: return WerkzeugErgebnis(text: "Unbekannte Aktion „\(aktion)“.", fehler: true)
        }
    }

    @MainActor private static func ausfuehren(_ a: JSONObjekt) async -> WerkzeugErgebnis {
        let stand = GedaechtnisStand.shared, bestand = GedaechtnisBestand.shared
        func text(_ k: String) -> String { (a[k] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines) }
        if !bestand.geladen { await bestand.auffrischen() }
        guard bestand.geladen else { return WerkzeugErgebnis(text: "Das Langzeitgedächtnis ist gerade nicht erreichbar: \(bestand.fehler)", fehler: true) }

        // Erst alles prüfen, dann umstellen: Eine unbekannte Kategorie soll das Bild nicht halb verändern.
        var pfad: [String]?, offen: GedaechtnisEintrag?
        if !text("kategorie").isEmpty {
            guard let p = bestand.meint(text("kategorie")) else {
                return WerkzeugErgebnis(text: "Eine Kategorie „\(text("kategorie"))“ gibt es nicht. Vorhanden: " + bestand.posten(unter: [], .menge).map { "\($0.name) \($0.anzahl)" }.joined(separator: ", "), fehler: true)
            }
            pfad = p
        }
        if !text("eintrag").isEmpty {
            let s = text("eintrag").lowercased()
            let gleich = bestand.eintraege.filter { $0.titel.lowercased() == s || $0.anzeigeTitel.lowercased() == s }
            let passend = gleich.isEmpty ? bestand.eintraege.filter { $0.anzeigeTitel.lowercased().contains(s) } : gleich
            guard let e = passend.first, passend.count == 1 || !gleich.isEmpty else {
                return WerkzeugErgebnis(text: passend.isEmpty ? "Einen Eintrag „\(text("eintrag"))“ gibt es nicht. Mit suche findest du Einträge nach Wörtern."
                    : "Das passt auf \(passend.count) Einträge: " + passend.prefix(12).map { "„\($0.anzeigeTitel)“" }.joined(separator: ", ") + ". Welcher?", fehler: true)
            }
            offen = e
        }
        if a["zuruecksetzen"] as? Bool == true { stand.sortierung = .aktualitaet; stand.pfad = []; stand.suche = ""; stand.offen = nil; stand.reiter = .eintraege }
        if let s = GedaechtnisSortierung(rawValue: text("sortierung")) { stand.sortierung = s; stand.reiter = .eintraege; stand.offen = nil }
        if let pfad { stand.pfad = pfad; stand.suche = ""; stand.reiter = .eintraege; stand.offen = nil }
        if a["suche"] is String { stand.suche = text("suche"); stand.reiter = .eintraege; stand.offen = nil }
        if let r = GedaechtnisStand.Reiter(rawValue: text("reiter")) { stand.reiter = r }
        if let z = (a["zoom"] as? Double) ?? (a["zoom"] as? Int).map(Double.init) { stand.zoome(auf: CGFloat(z)) }
        if let offen { stand.reiter = .eintraege; stand.offen = offen.id }
        stand.zeige()

        if stand.reiter == .fragen { return WerkzeugErgebnis(text: "Die offenen Fragen des Langzeitgedächtnisses stehen am Bildschirm (\(bestand.fragenOffen)).") }
        if stand.reiter == .verlauf { return WerkzeugErgebnis(text: "„Zuletzt geändert“ steht am Bildschirm.") }
        if let offen { return WerkzeugErgebnis(text: "Geöffnet: „\(offen.anzeigeTitel)“ [\(offen.kategorien.joined(separator: ", "))], angelegt \(GedaechtnisZeit.lang(offen.angelegt)), Inhalt vom \(GedaechtnisZeit.lang(offen.geaendert)).\n\(offen.text.prefix(4000))") }
        let liste = bestand.treffer(unter: stand.pfad, suche: stand.suche)
        var satz = "Am Bildschirm: \(bestand.eintraege.count) Einträge insgesamt, sortiert nach \(stand.sortierung.titel)"
        if !stand.pfad.isEmpty { satz += ", ausgewählt „\(stand.pfad.joined(separator: "/"))“" }
        if !stand.suche.isEmpty { satz += ", Suche „\(stand.suche)“" }
        if !stand.pfad.isEmpty || !stand.suche.isEmpty { satz += " mit \(liste.count) Treffern" }
        if !bestand.fehler.isEmpty { satz += ". Cortex antwortet gerade nicht, das ist der Stand vom \(bestand.bestaetigt.map { GedaechtnisZeit.lang($0) } ?? "letzten Abruf")" }
        return WerkzeugErgebnis(text: satz + ". Die neuesten: " + liste.prefix(8).map { "„\($0.anzeigeTitel)“ (\(GedaechtnisZeit.kurz($0.geaendert)))" }.joined(separator: ", "))
    }
}
