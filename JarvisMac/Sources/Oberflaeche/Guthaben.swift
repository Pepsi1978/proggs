import AppKit
import SwiftUI

/// Guthaben von Anthropic und Google, gelesen über die Werkzeuge des Handys oder die eigene Console-Anmeldung, und was die letzte Aufgabe gekostet hat.
@MainActor @Observable
final class Guthaben {
    static let shared = Guthaben()

    var anthropicText: String?
    /// Warum die letzte Abfrage keine Zahl lieferte. Dann ist anthropicRest, falls vorhanden, ein alter Stand.
    var anthropicHinweis: String?
    var anthropicRest: Double?
    var anthropicGewaehrt: Double?
    var kurs: Double?
    var googleText: String?
    var googleHinweis: String?
    var googleRest: Double?
    var googleGewaehrt: Double?
    var googleWaehrung = "€"
    var laedt = false
    /// Der Mac hat eine eigene Console-Anmeldung und liest das Guthaben dann selbst statt über das Handy.
    var macAngemeldet = ConsoleSitzung.angemeldet
    /// Die Console lehnt die gespeicherte Anmeldung gerade ab. Sie bleibt erhalten und wird weiter versucht, der Link zum Neuanmelden erscheint zusätzlich.
    var macAbgelaufen: Bool { macAbgelehntAm != nil }
    private var macAbgelehntAm: Date?
    var anmeldungOffen = false
    /// Die Google-Anmeldung dieses Macs wurde abgelehnt; der Stand kommt solange vom Handy.
    var googleAbgelaufen = false
    /// Die letzte Hintergrundabfrage beim Handy wurde zurückgestellt, weil niemand am Mac war; sie folgt, sobald wieder jemand da ist.
    private(set) var googleVerschoben = false
    /// Zuletzt lief ein Sprachgespräch: Wer spricht, ist da, auch ohne Tastatur und Maus.
    var letztesGespraech = Date.distantPast
    /// Seit 15 Minuten weder eine Eingabe an diesem Mac (auch keine über die Fernsteuerung) noch ein Sprachgespräch: Niemand sieht die Anzeige.
    var unbeobachtet: Bool { ErinnerungPlaner.leerlauf() > 900 && Date().timeIntervalSince(letztesGespraech) > 900 }
    /// Nur wenn neu anmelden hilft: Ein Netzfehler oder die Bot-Abwehr zählen nicht, ein alter Stand vom Handy nach dessen Ablehnung schon.
    var konsoleGetrennt: Bool {
        if macAbgelaufen { return anthropicRest == nil || anthropicHinweis != nil }
        return !macAngemeldet && ((anthropicRest == nil && !laedt) || anthropicHinweis?.contains("lehnt die Anmeldung") == true)
    }
    /// Was die letzte Aufgabe mit einem Claude-Modell gekostet hat, in Dollar: aus den Tokens der API, sofort und ohne Abfrage.
    var kosten: Double?

    private var geholt: Date?

    /// [hintergrund]: die regelmäßige Abfrage. Nur sie darf Google zurückstellen; wer eine Ansicht öffnet, bekommt den Stand immer.
    func laden(frisch: Bool = false, hintergrund: Bool = false) async {
        // Ein ausdrücklicher Wunsch wartet die laufende Abfrage ab, statt verloren zu gehen.
        if laedt && !frisch { return }
        while laedt { try? await Task.sleep(for: .milliseconds(300)) }
        laedt = true; defer { laedt = false }
        async let a: Void = anthropicLaden(frisch: frisch)
        async let g: Void = googleLaden(frisch: frisch, hintergrund: hintergrund)
        _ = await (a, g)
    }

    private func anthropicLaden(frisch: Bool) async {
        macAngemeldet = ConsoleSitzung.angemeldet
        var macFehler: String?
        // Nach einer Ablehnung fragt nur jede Stunde oder ein ausdrücklicher Wunsch die Console, sonst gleich das Handy.
        if macAngemeldet, !frisch, let macAbgelehntAm, Date().timeIntervalSince(macAbgelehntAm) < 3600 {
            macFehler = ConsoleSitzung.Fehler.abgelaufen.errorDescription
        } else if macAngemeldet {
            if !frisch, anthropicRest != nil, anthropicHinweis == nil, let geholt, Date().timeIntervalSince(geholt) < 900 { return }
            // Wer sich während des Abrufs an- oder abmeldet, macht dessen Ergebnis ungültig.
            let nr = ConsoleSitzung.nummer
            do {
                let s = try await ConsoleSitzung.stand()
                guard nr == ConsoleSitzung.nummer else { return }
                anthropicHinweis = nil
                macAbgelehntAm = nil
                anthropicText = s.satz; anthropicRest = s.rest; anthropicGewaehrt = s.gewaehrt
                if let k = s.kurs { kurs = k }
                geholt = Date()
                return
            } catch ConsoleSitzung.Fehler.abgelaufen {
                guard nr == ConsoleSitzung.nummer else { return }
                if macAbgelehntAm == nil { log("guthaben", "Console lehnt die Anmeldung ab, sie bleibt gespeichert", wo: "Guthaben") }
                macAbgelehntAm = Date()
                macFehler = ConsoleSitzung.Fehler.abgelaufen.errorDescription   // Das Handy kann vielleicht noch antworten.
            } catch {
                guard nr == ConsoleSitzung.nummer else { return }
                log("fehler", "Anthropic-Guthaben nicht abrufbar", wo: "Guthaben", fehler: error.localizedDescription, melden: false, ursache: error)
                macFehler = error.localizedDescription   // Das Handy kann vielleicht noch antworten.
            }
        }
        let r = await McpKlient.shared.rufe("anthropic_guthaben", frisch ? ["frisch": true] : [:], sekunden: 60)
        let t = McpKlient.ohneKontextHinweis(r.text)
        guard !r.fehler else {
            // Der Hinweis des Handys verweist auf dessen Einstellungen; am Mac steht der Link direkt darunter. Die Bot-Abwehr-Meldung sagt das Gegenteil und bleibt.
            anthropicHinweis = macFehler ?? (t.contains("anmelden") && !t.contains("hilft") ? "Für das Guthaben einmal bei der Anthropic-Konsole anmelden." : t)
            return
        }
        uebernehmen(t)
    }

    func abmelden() {
        ConsoleSitzung.abmelden()
        macAngemeldet = false
        macAbgelehntAm = nil
        anthropicRest = nil; anthropicGewaehrt = nil; anthropicText = nil; anthropicHinweis = nil; geholt = nil
    }

    private func uebernehmen(_ t: String) {
        guard let rest = Self.zahl(t, #"Übrig: ([0-9.,]+) \$"#) else { anthropicHinweis = t; return }
        // Das Handy hängt bei einem alten Stand den Grund an: Der Betrag darf dann nicht wie ein aktueller aussehen.
        let alterStand = ["Letzter Stand.", "Neue Abfrage gescheitert"].compactMap { t.range(of: $0) }.first
        anthropicHinweis = alterStand.map { String(t[$0.lowerBound...]) }
        anthropicText = alterStand.map { String(t[..<$0.lowerBound]) } ?? t
        anthropicRest = rest
        anthropicGewaehrt = Self.zahl(t, #"Übrig: [^\n]*? von ([0-9.,]+) \$"#)
        kurs = Self.zahl(t, #"Kurs 1 \$ = ([0-9.,]+) €"#)
        if alterStand == nil { geholt = Date() }
    }

    private func googleLaden(frisch: Bool, hintergrund: Bool) async {
        googleVerschoben = false
        if WebSitzungen.angemeldet("google") {
            do {
                googleUebernehmen(try await GoogleSitzung.stand(frisch: frisch))
                googleAbgelaufen = false
                return
            } catch GoogleSitzung.Fehler.abgelaufen {
                googleAbgelaufen = true
                log("guthaben", GoogleSitzung.Fehler.abgelaufen.localizedDescription, wo: "Konsolen")
            } catch {
                log("fehler", "Google-Guthaben am Mac nicht abrufbar", wo: "Konsolen", fehler: error.localizedDescription, melden: false, ursache: error)
            }
        } else { googleAbgelaufen = false }
        // Das Handy braucht für den frischen Stand 11 bis 34 Sekunden. Der Mac läuft Tag und Nacht, meist ohne dass jemand davor sitzt:
        // dann nicht alle 15 Minuten danach fragen, sondern erst wieder, wenn Frank da ist (Nachholen in AppSteuerung).
        if hintergrund, !frisch, unbeobachtet {
            googleVerschoben = true
            googleHinweis = "Jarvis fragt neu ab, sobald wieder jemand am Mac ist."
            return
        }
        let r = await McpKlient.shared.rufe("google_guthaben", frisch ? ["frisch": true] : [:], sekunden: 60)
        let t = McpKlient.ohneKontextHinweis(r.text)
        if r.fehler { googleHinweis = t; return }
        googleUebernehmen(t)
    }

    private func googleUebernehmen(_ t: String) {
        guard let rest = Self.zahl(t, #"übrig ([0-9.,]+) "#) else { googleHinweis = t; return }
        googleHinweis = nil
        googleText = t
        googleRest = rest
        googleGewaehrt = Self.zahl(t, #"übrig [0-9.,]+ \S+ von ([0-9.,]+) "#)
        if let m = t.range(of: #"übrig [0-9.,]+ (\S+) von"#, options: .regularExpression) {
            googleWaehrung = String(t[m].split(separator: " ")[2])
        }
    }

    // MARK: Text

    static func betrag(_ x: Double) -> String { x.formatted(.number.precision(.fractionLength(2)).locale(Locale(identifier: "de_DE"))) }

    private static func zahl(_ text: String, _ muster: String) -> Double? {
        guard let re = try? NSRegularExpression(pattern: muster),
              let m = re.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)), m.numberOfRanges > 1,
              let r = Range(m.range(at: 1), in: text) else { return nil }
        return Double(text[r].replacingOccurrences(of: ".", with: "").replacingOccurrences(of: ",", with: "."))
    }

    /// Der Satz des Handys als einzelne Punkte; die große Zahl steht schon darüber.
    static func punkte(_ text: String) -> [String] {
        text.replacingOccurrences(of: "z. B.", with: "z.\u{00A0}B.").replacingOccurrences(of: " · ", with: ". ").components(separatedBy: ". ")
            .map { $0.trimmingCharacters(in: CharacterSet(charactersIn: ". ")) }
            .filter { !$0.isEmpty }
    }
}

/// Modellwahl mit Guthaben und Kosten, in jeder Eingabeblase gleich: „12,34 $ −0,08 $ · Opus 5.6“.
struct ModellKapsel: View {
    @State private var einst = Einstellungen.shared
    @State private var guthaben = Guthaben.shared

    private var istClaude: Bool { einst.modellWahl.anbieter == .anthropic }
    /// Unter 5 € rot, sonst grün; ohne Kurs bleibt es grün (wie am Handy).
    private var knapp: Bool {
        guard let r = guthaben.anthropicRest, let k = guthaben.kurs else { return false }
        return r * k < 5
    }

    /// Kleine Beträge brauchen mehr Stellen: Eine Haiku-Antwort kostet oft weniger als einen Cent.
    static func kostenText(_ k: Double) -> String {
        k >= 0.01 ? Guthaben.betrag(k) : k.formatted(.number.precision(.fractionLength(4)).locale(Locale(identifier: "de_DE")))
    }

    var body: some View {
        Menu {
            ForEach(ModellWahl.alle) { m in
                Button { einst.modell = m.id } label: { Text(m.name + (m.id == einst.modell ? "  ✓" : "")) }
            }
            Divider()
            ForEach(["low", "medium", "high", "xhigh", "max"], id: \.self) { e in
                Button { einst.effort = e } label: { Text("Denkstufe \(e)" + (e == einst.effort ? "  ✓" : "")) }
            }
            Divider()
            if let r = guthaben.anthropicRest { Text("Anthropic: \(Guthaben.betrag(r)) $ übrig") }
            if let k = guthaben.kosten, k > 0 { Text("Letzte Aufgabe: \(Self.kostenText(k)) $ (Listenpreis)") }
            if let g = guthaben.googleRest { Text("Google: \(Guthaben.betrag(g)) \(guthaben.googleWaehrung) übrig") }
            if guthaben.macAbgelaufen || guthaben.konsoleGetrennt { Button("Bei der Anthropic-Konsole anmelden …") { guthaben.anmeldungOffen = true } }
            Button("Guthaben ansehen …") { EinstellungenAnsicht.startReiter = "guthaben"; AppSteuerung.shared.bereich = .einstellungen }
        } label: {
            HStack(spacing: 5) {
                if istClaude {
                    if let r = guthaben.anthropicRest {
                        // Ein alter Stand darf nicht wie ein aktueller grün aussehen.
                        Text("\(Guthaben.betrag(r)) $").font(.jarvis(11, .bold))
                            .foregroundStyle(guthaben.anthropicHinweis != nil ? Farbe.warnung : (knapp ? Farbe.rot : Farbe.gruen))
                    }
                    if let k = guthaben.kosten, k > 0 {
                        Text("−\(Self.kostenText(k)) $").font(.jarvis(11, .bold)).foregroundStyle(Farbe.rot)
                    }
                    if guthaben.anthropicRest != nil || (guthaben.kosten ?? 0) > 0 {
                        Text("·").font(.jarvis(11)).foregroundStyle(Farbe.text3)
                    }
                }
                if guthaben.konsoleGetrennt {
                    Label("Konsole nicht verbunden", systemImage: "exclamationmark.triangle.fill").font(.jarvis(11, .bold)).foregroundStyle(Farbe.rot)
                }
                Text(einst.modellWahl.name.replacingOccurrences(of: "Claude ", with: "")).font(.jarvis(12, .semibold)).foregroundStyle(Farbe.text2)
            }
            .lineLimit(1)
            .padding(.horizontal, 10).padding(.vertical, 8)
            .background(Capsule().fill(Farbe.glas(0.06)))
        }
        .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
        .help(guthaben.konsoleGetrennt ? "Anthropic-Konsole nicht verbunden: Kosten und Kostenveränderungen sind deshalb nicht sichtbar." : "Modell, Denkstufe und Guthaben")
    }
}

/// Einstellungen → Guthaben: je Anbieter eine Karte wie am Handy.
struct GuthabenAnsicht: View {
    @State private var g = Guthaben.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text("Geschenktes Guthaben wird immer vor deinem eigenen Geld verbraucht. Hier siehst du, wie viel noch übrig ist und wann es verfällt.")
                .font(.jarvis(13)).foregroundStyle(Farbe.text2)
            if g.konsoleGetrennt {
                Button { g.anmeldungOffen = true } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        Label("Anthropic-Konsole nicht verbunden", systemImage: "exclamationmark.triangle.fill").font(.jarvis(14, .bold)).foregroundStyle(Farbe.rot)
                        Text("Kosten und Kostenveränderungen sind deshalb nicht sichtbar. Klicken zum Anmelden.").font(.jarvis(13)).foregroundStyle(Farbe.text)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                    .background(RoundedRectangle(cornerRadius: 12).fill(Farbe.rot.opacity(0.14)))
                }
                .buttonStyle(.plain).pointerStyle(.link)
            }
            karte(titel: "Claude-Modelle (Anthropic)", symbol: "brain", erklaerung: "Bezahlt Jarvis' Kopf, wenn du ein Claude-Modell gewählt hast.",
                  rest: g.anthropicRest, gewaehrt: g.anthropicGewaehrt, einheit: "$", umrechnung: g.kurs, text: g.anthropicText, hinweis: g.anthropicHinweis) {
                if g.macAngemeldet {
                    Button("Am Mac bei der Anthropic-Konsole abmelden") { log("guthaben", "Am Mac bei der Console abgemeldet", wo: "Guthaben"); g.abmelden(); Task { await g.laden(frisch: true) } }
                        .buttonStyle(.plain).font(.jarvis(13, .semibold)).foregroundStyle(Farbe.text2)
                }
                if !g.macAngemeldet || g.macAbgelaufen {
                    Button { g.anmeldungOffen = true } label: {
                        Label("Bei der Anthropic-Konsole anmelden", systemImage: "arrow.up.right.square").font(.jarvis(13, .semibold)).underline()
                    }
                    .buttonStyle(.plain).foregroundStyle(Farbe.haupt).pointerStyle(.link)
                }
            }
            karte(titel: "Gemini-Stimmen (Google AI Studio)", symbol: "waveform", erklaerung: "Bezahlt das Vorlesen mit Gemini-TTS auf dem bezahlten Schlüssel.",
                  rest: g.googleRest, gewaehrt: g.googleGewaehrt, einheit: g.googleWaehrung, umrechnung: nil, text: g.googleText, hinweis: g.googleHinweis) { EmptyView() }
            HStack(spacing: 10) {
                KapselKnopf(symbol: "arrow.clockwise", titel: "Jetzt neu abfragen", hervorgehoben: true) { Task { await g.laden(frisch: true) } }
                if g.laedt { ProgressView().controlSize(.small) }
            }
            if let k = g.kosten, k > 0 {
                Text("Die letzte Aufgabe mit einem Claude-Modell hat zum Listenpreis \(ModellKapsel.kostenText(k)) $ gekostet, ohne Websuche.").font(.jarvis(13)).foregroundStyle(Farbe.text2)
            }
            Text("Die Anmeldung bei Google liegt auf dem Handy: Einstellungen → Guthaben.").font(.jarvis(12)).foregroundStyle(Farbe.text3)
        }
        .task { await g.laden() }
    }

    private func karte<Fuss: View>(titel: String, symbol: String, erklaerung: String, rest: Double?, gewaehrt: Double?, einheit: String, umrechnung: Double?, text: String?, hinweis: String?, @ViewBuilder fuss: () -> Fuss) -> some View {
        GlasKarte {
            VStack(alignment: .leading, spacing: 10) {
                KartenTitel(symbol: symbol, titel: titel)
                Text(erklaerung).font(.jarvis(12)).foregroundStyle(Farbe.text2)
                if let rest {
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Text("\(Guthaben.betrag(rest)) \(einheit)").font(.jarvis(30, .bold)).foregroundStyle(Farbe.haupt)
                        if let umrechnung { Text("≈ \(Guthaben.betrag(rest * umrechnung)) €").font(.jarvis(14)).foregroundStyle(Farbe.text2) }
                    }
                    if let gewaehrt, gewaehrt > 0 { balken(min(1, max(0, (gewaehrt - rest) / gewaehrt))) }
                    if let hinweis { Text("Alter Stand. " + hinweis).font(.jarvis(13)).foregroundStyle(Farbe.warnung).fixedSize(horizontal: false, vertical: true) }
                    if let text {
                        ForEach(Array(Guthaben.punkte(text).enumerated()), id: \.offset) { _, p in
                            Text("• " + p).font(.jarvis(13)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                } else {
                    Text(hinweis ?? "Lade …").font(.jarvis(13)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
                }
                fuss()
            }
        }
    }

    private func balken(_ anteil: Double) -> some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(Farbe.glas(0.08))
                Capsule().fill(Farbe.akzent).frame(width: geo.size.width * anteil)
            }
        }
        .frame(height: 8)
    }
}
