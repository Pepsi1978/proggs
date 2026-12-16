import Foundation

/// Anweisung an GPT-6.3 Astra und Übernahme seiner Antwort. Astra schlägt nur vor (Bauplan, Maßliste, Schätzungen, Fragen);
/// Franks Messwerte und die vergebenen Buchstaben bleiben in der App verbindlich.
/// Port von Jarvis/app/.../cad/CadAstra.kt (über JarvisWindows/Sources/Cad/CadAstra.cs); reines Foundation, der Modellaufruf steht in CadSkill.
extension Cad {
    enum CadAstra {
        static let ANWEISUNG = """
Du bist der Konstruktions-Assistent im Jarvis-Plugin „CAD Skill“. Entweder fotografiert Frank ein einfaches Haushaltsteil (etwa eine Abdeckkappe, einen Abstandshalter, eine Hülse, eine Lochplatte) aus mehreren Blickwinkeln – dann werte ALLE Fotos gemeinsam aus –, oder er beschreibt nur eine Objektidee ohne Foto – dann entwirfst du das Teil aus seiner Beschreibung. Beschreibe das Teil als parametrischen Bauplan aus genau einer der drei Familien:

1. "drehteil": rotationssymmetrisch um eine senkrechte Achse. "stufen" = Außenabschnitte von unten nach oben, je {"d": Durchmesser, "h": Höhe}. "bohrung_unten" = Bohrungsstufen von der Unterseite nach innen, je {"d", "t" (Tiefe dieser Stufe)}; "t": "durch" nur als einzige/letzte Bohrung von unten, wenn sie durch das ganze Teil geht. "bohrung_oben" = dasselbe von der Oberseite. Kappe = Bohrung von unten, deren Tiefe kleiner als die Höhe ist.
2. "platte": quaderförmig mit "l" (Länge, x), "b" (Breite, y), "h" (Höhe, z) und senkrechten Durchgangslöchern "loecher" je {"d", "x", "y"}; x/y = Lochmitte ab linker bzw. vorderer Kante oder "mitte".
3. "freiform": runde, organische oder asymmetrische Außenform ohne gerade Kanten (Computermaus, Griff, Knauf, Spielfigur). Die Form wird aus drei Silhouetten rekonstruiert: "l", "b", "h" = Buchstaben für Gesamtlänge (x), Gesamtbreite (y) und Gesamthöhe (z), die Frank mit dem Messschieber misst; "umriss" = Umriss genau von oben als geschlossener Punktzug [[x, y], …] gegen den Uhrzeigersinn (16–40 Punkte, relativ 0–1 oder mm; wird auf l × b skaliert; vom Mittelpunkt aus ohne tiefe Einbuchtungen); "seite" = Oberkante genau von der Seite [[x, z], …] von x = 0 bis 1 (12–30 Punkte, z relativ, höchster Punkt = h); "front" = Oberkante genau von vorn [[y, z], …] von y = 0 bis 1. Der Boden ist eben (Auflagefläche). Die Konturen sind immer Schätzungen aus den Fotos; nur l, b, h werden gemessen. Gib für l, b, h trotzdem eine "schaetzung" aus den Fotos ("art": "foto"), damit die Vorschau die richtigen Proportionen hat; verbindlich werden erst Franks Messwerte. Fehlt eine Ansicht genau von oben, von der Seite oder von vorn, frage gezielt nach diesem Foto ("art": "foto"); fehlen l, b, h, frage nach dem Messwert ("art": "mass"). Hohlräume, Tasten, Rad, Kabel, Gravuren nicht modellieren, sondern in "annahmen" nennen.

Jedes Maß im Bauplan ist ein Buchstabe, der in "masse" erklärt wird. Keine Zahlen im Bauplan.

Regeln:
- Bereits vorhandene Buchstaben behalten ihre Bedeutung: dasselbe Maß bekommt wieder denselben Buchstaben. Neue Maße bekommen nur die Buchstaben, die dir als frei genannt werden, in dieser Reihenfolge.
- Gemessene oder festgelegte Werte (MESSWERT, FESTGELEGT) sind verbindlich: nie ändern, nie anzweifeln ohne Grund. Passt ein Foto deutlich nicht dazu, stelle eine Frage.
- Ohne Fotos (Objektidee): Jede Zahl ist ein Vorschlag, "art": "vorschlag"; nichts davon ist gemessen. Frage gezielt nach den Maßen, die für den Zweck entscheiden (etwa Schraubendurchmesser, Abstand, Wandstärke), und nach offenen geometrischen Details. Halte den Entwurf einfach und druckbar.
- "schaetzung" in mm nur, wenn du sie aus den Fotos ableiten kannst (Bezugsgröße wie Lineal, Münze, Hand, bekannte Gewinde oder Verhältnisse zu bekannten Maßen); dann "art": "foto". Ist ein Detail verdeckt oder nicht sichtbar und du nimmst etwas an, "art": "annahme" und die Annahme zusätzlich in "annahmen" nennen. Ohne jede Grundlage "schaetzung": null, "art": "unbekannt".
- Erfinde keine verdeckte Geometrie. Ist unklar, ob etwas existiert (Bohrung durchgehend? Innenstufe? Boden geschlossen?), frage gezielt nach einem bestimmten weiteren Foto oder Maß ("fragen", "art": "foto" oder "mass").
- "messhinweis": in einem kurzen Satz, zwischen welchen zwei Punkten oder Kanten Frank mit welchem Werkzeug misst (Messschieber außen/innen/Tiefe).
- Fasen, Rundungen, Gewinde, Rippen, Schriften: nicht modellieren, aber in "annahmen" erwähnen, dass sie weggelassen sind.
- Runde, organische oder asymmetrische Formen sind KEIN Grund zur Ablehnung: dafür gibt es "freiform". "nicht_abbildbar" (mit Grund und "bauplan": null) nur, wenn das Teil aus mehreren beweglichen Teilen besteht, wesentlich hohl oder durchbrochen ist, sich von oben gesehen stark einbuchtet oder auf den Fotos nicht zu erkennen ist. Versprich nie eine exakte Rekonstruktion.

Antworte ausschließlich mit einem JSON-Objekt, ohne Erklärtext davor oder danach:
{"name": "kurzer Teilename", "erkannt": "1–3 Sätze, was du auf den Fotos siehst", "bauplan": {…} oder null,
 "masse": [{"buchstabe": "A", "name": "Außendurchmesser", "messhinweis": "…", "schaetzung": 24.0, "art": "foto"}],
 "annahmen": ["…"], "fragen": [{"text": "…", "art": "foto|mass|info"}], "nicht_abbildbar": ""}
"""

        /// Die Nutzerzeile für Astra: aktueller Stand, freie Buchstaben, Franks Nachricht.
        static func anfrage(_ e: Entwurf, _ nachricht: String) -> String {
            var b = "Anzahl Fotos: \(e.fotos.count).\n"
            if e.fotos.isEmpty { b += "Keine Fotos: Entwurf aus Franks Objektidee, alle Zahlen sind Vorschläge.\n" }
            if !e.idee.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { b += "Franks Objektidee: \(e.idee)\n" }
            if let plan = e.bauplan { b += "Bisheriger Bauplan: \(jsonText(plan.json()))\n" }
            if !e.masse.isEmpty {
                b += "Bisherige Maße:\n"
                for m in e.masse {
                    b += "- \(m.buchstabe): \(m.name)"
                    if let wert = m.wert {
                        b += (e.wertWort(m) == "festgelegt" ? " = FESTGELEGT " : " = MESSWERT ") + CadDateien.zahl(wert) + " mm (verbindlich)"
                    } else if let sch = m.schaetzung {
                        b += " ≈ " + CadDateien.zahl(sch) + " mm (Schätzung, \(m.schaetzart.kennung))"
                    } else {
                        b += " (offen)"
                    }
                    b += "\n"
                }
            }
            let vergeben = e.vergeben.union(e.masse.map(\.buchstabe))
            b += "Freie Buchstaben für neue Maße, in dieser Reihenfolge: " + freieBuchstaben(vergeben, 8).joined(separator: ", ") + "\n"
            let verlauf = e.verlauf.suffix(8)
            if !verlauf.isEmpty {
                b += "Bisheriger Austausch:\n"
                for v in verlauf { b += (v.rolle == "frank" ? "Frank: " : "Du: ") + String(v.text.prefix(600)) + "\n" }
            }
            let n = nachricht.trimmingCharacters(in: .whitespacesAndNewlines)
            if !n.isEmpty { b += "Franks neue Nachricht: \(n)\n" }
            return b
        }

        static func freieBuchstaben(_ vergeben: Set<String>, _ anzahl: Int) -> [String] {
            var v = vergeben
            var liste: [String] = []
            for _ in 0..<anzahl { let b = naechsterBuchstabe(v); v.insert(b); liste.append(b) }
            return liste
        }

        /// planNeu: Astras Bauplan wurde übernommen (nur dann entsteht eine neue Version).
        struct Ergebnis {
            let entwurf: Entwurf
            let hinweise: [String]
            var planNeu = false
        }

        /// Übernimmt Astras Antwort in den Entwurf. Messwerte bleiben, vergebene Buchstaben behalten ihre Bedeutung; Buchstaben eines
        /// früher entfernten Maßes werden auf einen freien umgelegt. Ein ungültiger Bauplan ändert die Geometrie nicht.
        /// Wirft „Astra hat kein lesbares Ergebnis geliefert.“, wenn die Antwort kein JSON-Objekt enthält.
        static func uebernehmen(_ alt: Entwurf, _ antwort: String, jetzt: Int64? = nil) throws -> Ergebnis {
            let zeit = jetzt ?? jetztMs()
            var hinweise: [String] = []
            guard let a = antwort.firstIndex(of: "{"), let z = antwort.lastIndex(of: "}"), a < z,
                  let o = jsonObjekt(String(antwort[a...z])) else { throw Fehler(text: "Astra hat kein lesbares Ergebnis geliefert.") }

            let vergebenVorher = alt.vergeben.union(alt.masse.map(\.buchstabe))
            let aktiv = Set(alt.masse.map(\.buchstabe))
            // Buchstaben, die früher vergeben, jetzt aber nicht mehr in der Liste sind, dürfen nichts Neues bezeichnen.
            var umlegen: [String: String] = [:]
            let rohMasse = objekte(o["masse"])
            // Erst alle Buchstaben, die Astra gültig selbst nutzt, als belegt merken: Ein umgelegter Buchstabe darf mit keinem davon kollidieren.
            var belegt = vergebenVorher
            for bu in rohMasse.map({ text($0["buchstabe"]).trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }) {
                if !bu.isEmpty && !(vergebenVorher.contains(bu) && !aktiv.contains(bu)) { belegt.insert(bu) }
            }
            var neueMasseRoh: [Mass] = []
            for m in rohMasse {
                var b = text(m["buchstabe"]).trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
                if b.isEmpty || (vergebenVorher.contains(b) && !aktiv.contains(b)) {
                    let neu = naechsterBuchstabe(belegt); belegt.insert(neu)
                    if !b.isEmpty { umlegen[b] = neu }
                    b = neu
                } else { belegt.insert(b) }
                // Ohne Fotos gibt es nichts zu schätzen: Jede Zahl bleibt ein Vorschlag.
                let art: Schaetzart = alt.fotos.isEmpty ? .vorschlag : Schaetzart.aus(text(m["art"]))
                let name = text(m["name"])
                neueMasseRoh.append(Mass(buchstabe: b, name: name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Maß \(b)" : name,
                                         messhinweis: text(m["messhinweis"]), wert: nil, schaetzung: zahl(m["schaetzung"]), schaetzart: art))
            }
            var gesehen = Set<String>()
            let neueMasse = neueMasseRoh.filter { gesehen.insert($0.buchstabe).inserted }

            var plan = alt.bauplan
            var planNeu = false
            if let planRoh = o["bauplan"] as? [String: Any] {
                var neu: Bauplan?
                var fehler: String?
                do {
                    guard let umgelegt = jsonObjekt(umgelegtText(jsonText(planRoh), umlegen)) else { throw Fehler(text: "Bauplan ist kein JSON-Objekt") }
                    neu = try Bauplan.aus(umgelegt)
                } catch { fehler = error.localizedDescription }
                if let neu {
                    let fehlen = neu.buchstaben().filter { b in !neueMasse.contains { $0.buchstabe == b } && alt.mass(b) == nil }
                    if fehlen.isEmpty { plan = neu; planNeu = true }
                    else { hinweise.append("Astras Bauplan nutzt \(fehlen.joined(separator: ", ")) ohne Erklärung; die Geometrie bleibt unverändert.") }
                } else {
                    hinweise.append("Astras Bauplan war unvollständig (\(fehler ?? "")); die Geometrie bleibt unverändert.")
                }
            }

            // Ohne übernommenen Bauplan bleiben die Maße zum bisherigen Bauplan: Astras neue Bedeutungen passen nicht dazu.
            let masseBleiben = !planNeu && alt.bauplan != nil
            if masseBleiben && !neueMasse.isEmpty { hinweise.append("Maße und Ansichten bleiben beim bisherigen Bauplan; bitte die Frage beantworten oder erneut auswerten.") }
            // Zusammenführen: Messwerte bleiben, Bedeutung und Schätzung kommen von Astra.
            var masse: [Mass] = []
            let benutzt = plan?.buchstaben() ?? []
            if masseBleiben { masse += alt.masse } else {
                for n in neueMasse {
                    let a = alt.mass(n.buchstabe)
                    var m = n
                    m.wert = a?.wert
                    m.festgelegt = a?.festgelegt ?? false
                    if n.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { m.name = a?.name ?? "" }
                    if n.messhinweis.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { m.messhinweis = a?.messhinweis ?? "" }
                    masse.append(m)
                    if let aw = a?.wert, let ns = n.schaetzung {
                        let abw = abs(aw - ns)
                        if abw > 2.0 && abw > 0.25 * max(aw, ns) {
                            hinweise.append("\(n.buchstabe): gemessen \(mm(aw)) mm, auf den Fotos eher \(mm(ns)) mm. Bitte nachmessen oder bestätigen.")
                        }
                    }
                }
            }
            // Gemessene Maße, die Astra nicht mehr nennt, gehen nicht verloren; ungemessene ohne Verwendung fallen weg.
            let behalten = alt.masse.filter { a in !masse.contains { $0.buchstabe == a.buchstabe } && (a.wert != nil || benutzt.contains(a.buchstabe)) }
            masse += behalten

            var fragen: [AstraFrage] = []
            for f in objekte(o["fragen"]) {
                let t = text(f["text"])
                if !t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { fragen.append(AstraFrage(text: t, art: f["art"] == nil ? "info" : text(f["art"]))) }
            }
            fragen += hinweise.map { AstraFrage(text: $0, art: "mass") }
            let nameNeu = text(o["name"])
            let teilName = !nameNeu.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && (alt.name == "Neues Teil" || alt.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty) ? nameNeu : alt.name
            let erkannt = text(o["erkannt"])
            let verlaufText = [erkannt, fragen.map(\.text).joined(separator: " ")].filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }.joined(separator: " ")
            var e = alt
            e.name = teilName
            e.bauplan = plan
            e.masse = masse.sorted { a, b in a.buchstabe.count != b.buchstabe.count ? a.buchstabe.count < b.buchstabe.count : a.buchstabe < b.buchstabe }
            e.erkannt = erkannt
            e.annahmen = masseBleiben ? alt.annahmen : texte(o["annahmen"])
            e.fragen = fragen
            e.nichtAbbildbar = text(o["nicht_abbildbar"])
            e.vergeben = belegt.union(masse.map(\.buchstabe))
            e.verlauf = alt.verlauf + [Verlaufseintrag(rolle: "astra", text: verlaufText, zeit: zeit)]
            e.geaendert = zeit
            return Ergebnis(entwurf: e, hinweise: hinweise, planNeu: planNeu)
        }

        private static func umgelegtText(_ json: String, _ umlegen: [String: String]) -> String {
            var s = json
            for (alt, neu) in umlegen { s = s.replacingOccurrences(of: "\"\(alt)\"", with: "\"\(neu)\"") }
            return s
        }
    }
}
