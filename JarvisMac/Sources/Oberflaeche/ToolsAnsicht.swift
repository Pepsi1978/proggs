import SwiftUI

/// Bereich „Tools“: die Tools des Handys am Mac. Jede Karte öffnet das Tool; Listen und Langzeitgedächtnis haben eigene Bereiche in der Leiste.
struct ToolsAnsicht: View {
    enum Tool: String, CaseIterable, Identifiable {
        case atem, mentalitaet, listen, veraenderungen, entscheidungen, langzeitgedaechtnis
        var id: String { rawValue }
        var titel: String {
            switch self {
            case .atem: return "Atemübungen"
            case .mentalitaet: return "Mentalität"
            case .listen: return "Listen"
            case .veraenderungen: return "Veränderungen"
            case .entscheidungen: return "Entscheidungen"
            case .langzeitgedaechtnis: return "Langzeitgedächtnis"
            }
        }
        var satz: String {
            switch self {
            case .atem: return "Geführt atmen, mit Ansage und Atemgeräusch"
            case .mentalitaet: return "Deine mentalen Sätze, in Ruhe vorgelesen"
            case .listen: return "Einkauf, To-dos und alles zum Abhaken"
            case .veraenderungen: return "Was du in deinem Leben gerade änderst"
            case .entscheidungen: return "Entschieden, mit dem Warum dahinter"
            case .langzeitgedaechtnis: return "Alles, was Cortex über dich weiß"
            }
        }
        var symbol: String {
            switch self {
            case .atem: return "wind"
            case .mentalitaet: return "quote.bubble.fill"
            case .listen: return "checklist"
            case .veraenderungen: return "arrow.triangle.2.circlepath"
            case .entscheidungen: return "signpost.right.fill"
            case .langzeitgedaechtnis: return "brain"
            }
        }
        /// Die Akzente der Karten am Handy.
        var akzent: Color {
            switch self {
            case .atem: return Color(red: 0x3E / 255, green: 0xE0 / 255, blue: 0xB8 / 255)
            case .mentalitaet: return Color(red: 0x9C / 255, green: 0x8C / 255, blue: 1)
            case .listen: return Color(red: 1, green: 0xB2 / 255, blue: 0x59 / 255)
            case .veraenderungen: return Color(red: 1, green: 0x6E / 255, blue: 0x87 / 255)
            case .entscheidungen: return Color(red: 0x3F / 255, green: 0xB6 / 255, blue: 0xE8 / 255)
            case .langzeitgedaechtnis: return Color(red: 0x9B / 255, green: 0xD0 / 255, blue: 0x5A / 255)
            }
        }
    }
    /// Außerhalb der Ansicht, damit die Sprache ein Tool öffnen kann.
    @MainActor @Observable final class Stand { static let shared = Stand(); var tool: Tool? }
    @State private var stand = Stand.shared
    @State private var atem = AtemUebung.shared

    @MainActor static func oeffne(_ t: Tool?) {
        switch t {
        case .listen: AppSteuerung.shared.bereich = .listen
        case .langzeitgedaechtnis: AppSteuerung.shared.bereich = .gedaechtnis
        default:
            // Sonst läge das Tool unsichtbar hinter der Atembühne. Atemübungen selbst zeigt sie ja schon.
            if t != .atem || AtemUebung.shared.fertig { AtemUebung.shared.verlasse() }
            Stand.shared.tool = t; AppSteuerung.shared.bereich = .tools
        }
    }

    var body: some View {
        if atem.profil != nil, !atem.verlassen { AtemBuehne() } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    if let p = atem.profil {
                        HStack(spacing: 10) {
                            Text("Atemübung „\(p.name)“ ist pausiert").font(.jarvis(14, .semibold))
                            Spacer()
                            KapselKnopf(symbol: "play.fill", titel: "Weiter", hervorgehoben: true) { atem.weiter() }
                            KapselKnopf(symbol: "stop.fill", titel: "Beenden") { atem.beenden() }
                        }
                        .padding(14).background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Tool.atem.akzent.opacity(0.12)))
                        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Tool.atem.akzent.opacity(0.4)))
                    }
                    if let t = stand.tool {
                        HStack(spacing: 12) {
                            RundKnopf(symbol: "chevron.left", hilfe: "Alle Tools") { stand.tool = nil }.keyboardShortcut(.cancelAction)
                            Text(t.titel).font(.jarvis(26, .bold))
                            Spacer()
                        }
                        switch t {
                        case .atem: AtemProfileSeite()
                        case .mentalitaet: MentalitaetSeite()
                        case .veraenderungen: VeraenderungenSeite()
                        case .entscheidungen: EntscheidungenSeite()
                        case .listen, .langzeitgedaechtnis: EmptyView()
                        }
                    } else {
                        Text("Tools").font(.jarvis(26, .bold))
                        if MentalSpieler.shared.quelle != nil { MentalLeiste() }
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 230), spacing: 14)], spacing: 14) { ForEach(Tool.allCases) { t in ToolKarte(tool: t) { Self.oeffne(t) } } }
                    }
                }
                .frame(maxWidth: 1040, alignment: .leading).padding(36).frame(maxWidth: .infinity)
            }
        }
    }
}

private struct ToolKarte: View {
    let tool: ToolsAnsicht.Tool
    let aktion: () -> Void
    @State private var schwebt = false
    var body: some View {
        Button(action: aktion) {
            VStack(alignment: .leading, spacing: 12) {
                Image(systemName: tool.symbol).font(.system(size: 34, weight: .medium)).foregroundStyle(tool.akzent)
                    .frame(maxWidth: .infinity).frame(height: 110)
                    .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(RadialGradient(colors: [tool.akzent.opacity(0.28), tool.akzent.opacity(0.06)], center: .center, startRadius: 4, endRadius: 130)))
                Text(tool.titel).font(.jarvis(16, .semibold)).foregroundStyle(Farbe.text)
                Text(tool.satz).font(.jarvis(12.5)).foregroundStyle(Farbe.text2).lineLimit(2, reservesSpace: true).multilineTextAlignment(.leading)
            }
            .padding(14).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Farbe.glas(schwebt ? 0.09 : 0.05)))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(schwebt ? tool.akzent.opacity(0.6) : Farbe.linie))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain).onHover { schwebt = $0 }
    }
}

/// Meldung der letzten Änderung und Zustand der Verbindung zum Handy, oben auf jeder Tool-Seite.
private struct ToolStatus: View {
    let geladen: Bool
    /// Anfang der Werkzeugnamen dieses Tools: Nur deren Meldungen gehören hierher.
    let werkzeug: String
    let neu: () async -> Void
    @State private var tools = HandyTools.shared
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if !tools.fehler.isEmpty {
                HStack(spacing: 10) {
                    Text(tools.fehler + (geladen ? " Gezeigt wird der letzte Stand." : "")).font(.jarvis(13)).foregroundStyle(Farbe.warnung)
                    KapselKnopf(symbol: "arrow.clockwise", titel: "Erneut versuchen") { Task { await neu() } }
                }
            } else if !geladen { ProgressView().controlSize(.small) }
            if !tools.meldung.isEmpty, tools.meldungVon.hasPrefix(werkzeug) { Text(tools.meldung).font(.jarvis(13)).foregroundStyle(tools.meldungSchlecht ? Farbe.warnung : Farbe.gruen).textSelection(.enabled) }
        }
    }
}

private struct ToolFeld: View {
    let titel: String
    @Binding var text: String
    var mehrzeilig = false
    var body: some View {
        TextField(titel, text: $text, axis: mehrzeilig ? .vertical : .horizontal).textFieldStyle(.plain).font(.jarvis(14)).lineLimit(mehrzeilig ? 2...14 : 1...1)
            .padding(.horizontal, 12).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 12).fill(Farbe.glas(0.05))).overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Farbe.linie))
    }
}

/// Angefangene Eingaben der Tools. Außerhalb der Seiten, damit Esc, ein anderes Tool oder ein anderer Bereich nichts verwirft: Weg sind sie erst nach dem
/// Speichern oder mit „Abbrechen“.
@MainActor @Observable private final class ToolEntwuerfe {
    static let shared = ToolEntwuerfe()
    struct Eingabe: Equatable { var eins = "", zwei = "" }
    /// Je Formular ein Eintrag („v:neu“, „v:17“ …): Es steht offen, solange es ihn gibt.
    var texte: [String: Eingabe] = [:]
    var atem: AtemProfileSeite.Entwurf?

    /// Ändert am Handy und schließt danach das Formular, außer Frank hat inzwischen weitergeschrieben.
    func aendere(_ werkzeug: String, _ a: JSONObjekt, _ formular: String?, danach: @escaping () async -> Void, fertig: @escaping () -> Void) {
        let gesendet = formular.flatMap { texte[$0] }
        Task {
            guard await HandyTools.shared.aendere(werkzeug, a, danach: danach) else { return }
            if let formular, texte[formular] == gesendet { texte[formular] = nil }
            fertig()
        }
    }
}

/// Ein oder zwei Textfelder mit Abbrechen und Speichern, deren Inhalt als Entwurf bleibt.
private struct ToolFormular: View {
    let schluessel: String
    let eins: String
    var zwei: String? = nil
    var einsMehrzeilig = false
    let speichern: String
    /// Bekommt die Texte ohne Leerraum am Rand.
    let tun: (ToolEntwuerfe.Eingabe) -> Void
    @State private var tools = HandyTools.shared
    @State private var ablage = ToolEntwuerfe.shared
    var body: some View {
        ToolFeld(titel: eins, text: feld(\.eins), mehrzeilig: einsMehrzeilig)
        if let zwei { ToolFeld(titel: zwei, text: feld(\.zwei), mehrzeilig: true) }
        HStack(spacing: 10) {
            KapselKnopf(symbol: "xmark", titel: "Abbrechen") { ablage.texte[schluessel] = nil }
            KapselKnopf(symbol: "checkmark", titel: tools.arbeitet ? "Wird gespeichert …" : speichern, hervorgehoben: true) {
                if let w = ablage.texte[schluessel] { tun(.init(eins: knapp(w.eins), zwei: knapp(w.zwei))) }
            }
            .disabled(tools.arbeitet || knapp(ablage.texte[schluessel]?.eins ?? "").isEmpty)
        }
    }
    private func feld(_ k: WritableKeyPath<ToolEntwuerfe.Eingabe, String>) -> Binding<String> {
        Binding(get: { ablage.texte[schluessel]?[keyPath: k] ?? "" }, set: { ablage.texte[schluessel]?[keyPath: k] = $0 })
    }
}

private struct ToolZeile<Inhalt: View>: View {
    @ViewBuilder var inhalt: Inhalt
    var body: some View {
        VStack(alignment: .leading, spacing: 8) { inhalt }
            .padding(16).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(Farbe.glas(0.045))).overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(Farbe.linie))
    }
}

private func knapp(_ s: String) -> String { s.trimmingCharacters(in: .whitespacesAndNewlines) }

// MARK: - Atemübungen

private struct AtemProfileSeite: View {
    @State private var tools = HandyTools.shared
    @State private var ablage = ToolEntwuerfe.shared
    @State private var loeschen: AtemProfil?
    private var bearbeite: Entwurf? { get { ablage.atem } nonmutating set { ablage.atem = newValue } }

    /// Zeiten als Text, damit Frank „4,5“ tippen kann.
    struct Entwurf: Equatable { var alt: AtemProfil?; var name = "", ein = "4", halt1 = "0", aus = "6", halt2 = "0", zyklen = "20", vorlesen = true, geraeusch = true }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            ToolStatus(geladen: tools.profile != nil, werkzeug: "atemuebung") { await tools.ladeDaten() }
            if bearbeite != nil { editor } else { KapselKnopf(symbol: "plus", titel: "Neues Profil") { bearbeite = Entwurf() } }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 270), spacing: 12)], spacing: 12) {
                ForEach(tools.profile ?? []) { p in
                    ToolZeile {
                        HStack(spacing: 9) { Circle().fill(Self.farbe(p)).frame(width: 11, height: 11); Text(p.name).font(.jarvis(17, .semibold)); Spacer(); Text(AtemProfil.dauerText(p.dauer)).font(.system(size: 13, design: .monospaced)).foregroundStyle(Farbe.text2) }
                        Text("\(p.muster) s · \(p.zyklen) Züge").font(.jarvis(13)).foregroundStyle(Farbe.text2)
                        Text(Self.beiwerk(p)).font(.jarvis(12)).foregroundStyle(Farbe.text3)
                        HStack(spacing: 8) {
                            KapselKnopf(symbol: "play.fill", titel: "Starten", hervorgehoben: true) { AtemUebung.shared.starten(p) }
                            Spacer()
                            RundKnopf(symbol: "pencil", hilfe: "Bearbeiten", groesse: 32) {
                                bearbeite = Entwurf(alt: p, name: p.name, ein: AtemProfil.sekunden(p.ein), halt1: AtemProfil.sekunden(p.halt1), aus: AtemProfil.sekunden(p.aus), halt2: AtemProfil.sekunden(p.halt2), zyklen: "\(p.zyklen)", vorlesen: p.vorlesen, geraeusch: p.geraeusch)
                            }
                            .disabled(bearbeite != nil)
                            RundKnopf(symbol: "trash", hilfe: "Löschen", groesse: 32) { loeschen = p }
                        }
                        .disabled(tools.arbeitet)
                    }
                }
            }
        }
        .task { await tools.ladeDaten() }
        .onDisappear { tools.melde("") }
        .alert("Profil löschen?", isPresented: Binding(get: { loeschen != nil }, set: { if !$0 { loeschen = nil } }), presenting: loeschen) { p in
            Button("Löschen", role: .destructive) { Task { await tools.aendere("atemuebung", ["aktion": "profil_loeschen", "profil": p.name]) { await tools.ladeDaten() } } }
            Button("Abbrechen", role: .cancel) {}
        } message: { p in Text("„\(p.name)“ verschwindet auch auf Handy und Tablet.") }
    }

    private static func farbe(_ p: AtemProfil) -> Color { Color(red: Double(p.farbe >> 16 & 255) / 255, green: Double(p.farbe >> 8 & 255) / 255, blue: Double(p.farbe & 255) / 255) }
    private static func beiwerk(_ p: AtemProfil) -> String {
        let n = p.alleSaetze.count
        return [p.vorlesen ? "Ansage" : "ohne Ansage", p.geraeusch ? "Atemgeräusch" : "ohne Atemgeräusch", n == 0 ? nil : n == 1 ? "1 Satz" : "\(n) Sätze"].compactMap { $0 }.joined(separator: " · ")
    }
    private func schalter(_ k: WritableKeyPath<Entwurf, Bool>) -> Binding<Bool> { Binding(get: { bearbeite?[keyPath: k] ?? true }, set: { bearbeite?[keyPath: k] = $0 }) }
    private func feld(_ k: WritableKeyPath<Entwurf, String>) -> Binding<String> { Binding(get: { bearbeite?[keyPath: k] ?? "" }, set: { bearbeite?[keyPath: k] = $0 }) }

    private var editor: some View {
        ToolZeile {
            Text(bearbeite?.alt == nil ? "Neues Profil" : "Profil bearbeiten").font(.jarvis(15, .semibold))
            ToolFeld(titel: "Name", text: feld(\.name))
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 130), spacing: 10)], spacing: 10) {
                zahl("Einatmen (s)", \.ein); zahl("Halten (s)", \.halt1); zahl("Ausatmen (s)", \.aus); zahl("Halten (s)", \.halt2); zahl("Atemzüge", \.zyklen)
            }
            HStack(spacing: 18) { Toggle("Ansage", isOn: schalter(\.vorlesen)); Toggle("Atemgeräusch", isOn: schalter(\.geraeusch)) }.toggleStyle(.switch).tint(Farbe.haupt).font(.jarvis(13))
            Text("Farbe, eigene Sätze, Begrüßung und Abschluss stellst du am Handy ein.").font(.jarvis(12)).foregroundStyle(Farbe.text3)
            HStack(spacing: 10) {
                KapselKnopf(symbol: "xmark", titel: "Abbrechen") { bearbeite = nil }
                KapselKnopf(symbol: "checkmark", titel: tools.arbeitet ? "Wird gespeichert …" : "Speichern", hervorgehoben: true) { speichern() }.disabled(tools.arbeitet || knapp(bearbeite?.name ?? "").isEmpty)
            }
        }
    }
    private func zahl(_ t: String, _ k: WritableKeyPath<Entwurf, String>) -> some View {
        VStack(alignment: .leading, spacing: 4) { Text(t).font(.jarvis(12)).foregroundStyle(Farbe.text2); ToolFeld(titel: "0", text: feld(k)) }
    }
    private func speichern() {
        guard let b = bearbeite else { return }
        // Nie zwei Profile gleichen Namens: Das Handy ändert, startet und löscht sie nach dem Namen.
        let n = knapp(b.name)
        if tools.profile?.contains(where: { $0.id != b.alt?.id && $0.name.caseInsensitiveCompare(n) == .orderedSame }) == true {
            tools.melde("Ein Profil „\(n)“ gibt es schon. Bitte einen anderen Namen nehmen.", schlecht: true, von: "atemuebung"); return
        }
        var a: JSONObjekt = ["aktion": "profil_speichern", "profil": b.alt?.name ?? n, "ein": b.ein, "halten_ein": b.halt1.isEmpty ? "0" : b.halt1, "aus": b.aus, "halten_aus": b.halt2.isEmpty ? "0" : b.halt2,
                             "zyklen": Int(b.zyklen) ?? b.alt?.zyklen ?? 10, "vorlesen": b.vorlesen, "geraeusch": b.geraeusch]
        if let alt = b.alt, alt.name != n { a["neuer_name"] = n }
        Task { if await tools.aendere("atemuebung", a, danach: { await tools.ladeDaten() }), bearbeite == b { bearbeite = nil } }
    }
}

/// Die laufende Übung über den ganzen Bereich: eine Blase, die beim Einatmen (grün) wächst, beim Halten (gelb) steht und beim Ausatmen (orange) schrumpft.
/// Dunkel in jedem Design, wie am Handy.
struct AtemBuehne: View {
    @State private var atem = AtemUebung.shared
    private static let gruen = Color(red: 0x3D / 255, green: 0xDC / 255, blue: 0x97 / 255), gelb = Color(red: 1, green: 0xD2 / 255, blue: 0x5A / 255)
    private static let orange = Color(red: 1, green: 0x8A / 255, blue: 0x3D / 255), ruhe = Color(red: 0x7F / 255, green: 0xB8 / 255, blue: 1)
    /// Teilchen um die Blase: fester Zufall, damit sie nicht springen.
    private static let teilchen: [(winkel: Double, abstand: Double, tempo: Double, groesse: Double, phase: Double)] = (0..<54).map { i in
        func z(_ n: Int) -> Double { let x = sin(Double(i * 7 + n) * 78.233) * 43758.5453; return x - x.rounded(.down) }
        return (z(1) * 2 * .pi, 1.12 + z(2) * 0.95, (z(3) - 0.5) * 0.22, 1.2 + z(4) * 2.6, z(5) * 6.283)
    }

    var body: some View {
        TimelineView(.animation(paused: atem.pausiert || !AppSteuerung.shared.appVorn)) { tl in
            let t = atem.zeit(), x = atem.abschnitt(t), uhr = tl.date.timeIntervalSinceReferenceDate
            VStack(spacing: 0) {
                HStack {
                    Text(atem.profil?.name ?? "").font(.jarvis(20, .semibold))
                    Spacer()
                    RundKnopf(symbol: "xmark", hilfe: "Übung beenden") { atem.beenden() }.keyboardShortcut(.cancelAction)
                }
                .padding(24)
                ZStack {
                    Canvas { ctx, size in Self.zeichne(&ctx, size, t, uhr, atem.plan, x) }
                    VStack(spacing: 4) {
                        Text(atem.bereitet ? "Gleich geht es los" : x?.1.phase.anzeige ?? "Gut gemacht").font(.jarvis(34, .semibold)).shadow(color: .black.opacity(0.5), radius: 8)
                        if let a = x?.1, a.zyklus > 0 { Text("\(max(1, Int((a.ende - t).rounded(.up))))").font(.jarvis(24, .light)).opacity(0.85) }
                    }
                }
                // Feste Höhe, damit die Blase nicht springt, wenn ein Satz kommt und geht.
                Text(atem.satz ?? " ").font(.jarvis(20, .medium)).multilineTextAlignment(.center).lineLimit(2).frame(maxWidth: 640).frame(height: 56).padding(.horizontal, 24)
                    .animation(.easeInOut(duration: 0.3), value: atem.satz)
                fuss(t, x?.1).frame(maxWidth: 520).padding(24)
            }
        }
        .foregroundStyle(Color.white)
        .background(LinearGradient(colors: [Color(red: 0.03, green: 0.06, blue: 0.11), Color(red: 0.05, green: 0.04, blue: 0.10)], startPoint: .top, endPoint: .bottom))
    }

    @ViewBuilder private func fuss(_ t: Double, _ a: AtemUebung.Abschnitt?) -> some View {
        VStack(spacing: 14) {
            HStack(spacing: 18) {
                Toggle("Ansage", isOn: $atem.vorlesen).toggleStyle(.switch)
                Toggle("Atem", isOn: $atem.geraeusch).toggleStyle(.switch)
                Slider(value: $atem.pegel, in: 0...1).frame(maxWidth: 160).disabled(!atem.geraeusch).accessibilityLabel("Lautstärke des Atemgeräuschs")
            }
            .font(.jarvis(13)).tint(Self.gruen).environment(\.colorScheme, .dark)
            if atem.bereitet {
                HStack(spacing: 10) { ProgressView().controlSize(.small); Text("Die Stimme wird vorbereitet …").font(.jarvis(13)).opacity(0.65) }.environment(\.colorScheme, .dark).frame(height: 64)
            } else if a == nil, let p = atem.profil {
                HStack(spacing: 12) {
                    KapselKnopf(symbol: "arrow.clockwise", titel: "Nochmal") { atem.starten(p) }
                    KapselKnopf(symbol: "checkmark", titel: "Schließen", hervorgehoben: true) { atem.beenden() }
                }
                .environment(\.colorScheme, .dark)
            } else {
                HStack {
                    Text(a.map { $0.zyklus > 0 ? "Zug \($0.zyklus) von \(atem.profil?.zyklen ?? 0)" : "" } ?? "")
                    Spacer()
                    Text("noch " + AtemProfil.dauerText(max(0, atem.gesamt - t)))
                }
                .font(.jarvis(13)).opacity(0.65)
                ProgressView(value: min(1, max(0, t / max(1, atem.gesamt)))).tint(Self.gruen)
                Button { atem.pausiert ? atem.weiter() : atem.pause() } label: {
                    Image(systemName: atem.pausiert ? "play.fill" : "pause.fill").font(.system(size: 24)).frame(width: 64, height: 64)
                        .background(Circle().fill(Color.white.opacity(0.10))).overlay(Circle().strokeBorder(Color.white.opacity(0.22))).contentShape(Circle())
                }
                .buttonStyle(.plain).keyboardShortcut(.space, modifiers: []).help(atem.pausiert ? "Weiter" : "Pause")
            }
        }
    }

    private static func farbe(_ p: AtemUebung.Phase?) -> Color {
        switch p {
        case .ein: return gruen
        case .haltOben, .haltUnten: return gelb
        case .aus: return orange
        default: return ruhe
        }
    }

    private static func zeichne(_ ctx: inout GraphicsContext, _ size: CGSize, _ t: Double, _ uhr: Double, _ plan: [AtemUebung.Abschnitt], _ x: (Int, AtemUebung.Abschnitt)?) {
        func weich(_ v: Double) -> Double { 0.5 - 0.5 * cos(.pi * min(max(v, 0), 1)) }
        let klein = 0.07
        var s = 0.6, anteil = 0.0, c = ruhe
        if let (i, a) = x {
            let v = min(1, max(0, (t - a.start) / max(0.01, a.dauer)))
            let vorher = i > 0 ? plan[i - 1].phase : nil
            c = farbe(vorher ?? a.phase).mix(with: farbe(a.phase), by: weich((t - a.start) / 0.8))
            let beben = (sin(t * 45.9) * 0.6 + sin(t * 69.7) * 0.4) * 0.011
            switch a.phase {
            case .ein: s = klein + (1 - klein) * weich(v)
            case .haltOben: s = 1 + beben
            case .aus: s = 1 - (1 - klein) * weich(v)
            case .haltUnten: s = klein + beben * 0.3
            case .intro: s = klein + 0.45 * weich(1 - v)
            case .ausklang:
                let von = vorher == .ein || vorher == .haltOben ? 1.0 : klein
                s = von + (0.6 + 0.03 * sin(t / 1.6) - von) * weich((t - a.start) / 3)
            }
            if a.zyklus > 0 { anteil = v }
        }
        let m = CGPoint(x: size.width / 2, y: size.height / 2), maxR = min(size.width, size.height) * 0.38, r = maxR * s
        func kreis(_ p: CGPoint, _ rad: Double) -> Path { Path(ellipseIn: CGRect(x: p.x - rad, y: p.y - rad, width: rad * 2, height: rad * 2)) }
        // Höchstens bis zum Rand der Fläche, sonst schnitte sie den Lichthof sichtbar ab.
        let hof = min(r * 2.4, min(size.width, size.height) / 2)
        ctx.fill(kreis(m, hof), with: .radialGradient(Gradient(colors: [c.opacity(0.34), c.opacity(0.10), .clear]), center: m, startRadius: 0, endRadius: hof))
        for p in teilchen {
            let w = p.winkel + uhr * p.tempo, d = maxR * 0.12 + r * p.abstand + maxR * 0.06 * sin(uhr / 2.4 + p.phase)
            ctx.fill(kreis(CGPoint(x: m.x + cos(w) * d, y: m.y + sin(w) * d), p.groesse * 0.9), with: .color(Color.white.mix(with: c, by: 0.4).opacity(0.25 + 0.35 * (0.5 + 0.5 * sin(uhr / 0.9 + p.phase * 3)))))
        }
        var plus = ctx
        plus.blendMode = .plusLighter
        for j in 0..<7 {
            let w = uhr * 0.045 + s * 0.9 + Double(j) * 2 * .pi / 7, p = CGPoint(x: m.x + cos(w) * r * 0.42, y: m.y + sin(w) * r * 0.42)
            plus.fill(kreis(p, r * 0.62), with: .radialGradient(Gradient(colors: [c.mix(with: .white, by: 0.25).opacity(0.30), c.opacity(0.10), .clear]), center: p, startRadius: 0, endRadius: r * 0.62))
        }
        let k = r * 0.8, licht = CGPoint(x: m.x - k * 0.28, y: m.y - k * 0.32)
        ctx.fill(kreis(m, k), with: .radialGradient(Gradient(colors: [c.mix(with: .white, by: 0.55), c, c.mix(with: Color(red: 0.04, green: 0.07, blue: 0.13), by: 0.45)]), center: licht, startRadius: 0, endRadius: k * 1.35))
        ctx.stroke(kreis(m, k), with: .color(.white.opacity(0.22)), lineWidth: 1.2)
        let ring = maxR * 1.18
        ctx.stroke(kreis(m, ring), with: .color(.white.opacity(0.07)), lineWidth: 3.5)
        if anteil > 0 {
            ctx.stroke(Path { $0.addArc(center: m, radius: ring, startAngle: .degrees(-90), endAngle: .degrees(-90 + 360 * anteil), clockwise: false) }, with: .color(c), style: StrokeStyle(lineWidth: 3.5, lineCap: .round))
        }
    }
}

// MARK: - Mentalität

/// Was gerade vorgelesen wird, mit Pause und Stopp. Steht auch auf der Übersicht, solange es läuft.
private struct MentalLeiste: View {
    @State private var tools = HandyTools.shared
    @State private var spieler = MentalSpieler.shared
    private let akzent = ToolsAnsicht.Tool.mentalitaet.akzent

    var body: some View {
        HStack(spacing: 16) {
            VStack(alignment: .leading, spacing: 5) {
                Text(spieler.schritt?.text ?? "Gleich geht es los").font(.jarvis(18, .semibold)).lineLimit(3).fixedSize(horizontal: false, vertical: true)
                TimelineView(.periodic(from: .now, by: 1)) { _ in Text(lage).font(.jarvis(12.5)).foregroundStyle(Farbe.text2) }
            }
            Spacer(minLength: 8)
            RundKnopf(symbol: spieler.pausiert ? "play.fill" : "pause.fill", hilfe: spieler.pausiert ? "Weiterlesen" : "Pause", aktiv: spieler.pausiert, farbe: akzent, groesse: 46) { spieler.pausiert ? spieler.weiter() : spieler.pause() }
            RundKnopf(symbol: "stop.fill", hilfe: "Vorlesen beenden", groesse: 46) { spieler.beenden() }
        }
        .padding(18).frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(akzent.opacity(0.14)))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(akzent.opacity(0.5)))
    }

    private var lage: String {
        var t = [spieler.pausiert ? "Pausiert" : spieler.phase == .laedt ? "Stimme lädt" : spieler.phase == .ruht ? "Pause" : "Liest vor"]
        switch spieler.quelle {
        case .zufall: t.append("Zufall über alle Reiter")
        case .reiter(let id): t.append(tools.mentalReiter.first { $0.id == id }?.name ?? "Reiter")
        case nil: break
        }
        if let s = spieler.schritt, s.gesamt > 1 { t.append("\(s.wiederholung) von \(s.gesamt)") }
        if spieler.durchlauf > 1 { t.append("Durchlauf \(spieler.durchlauf)") }
        if let e = spieler.schlafEnde { t.append("endet in " + AtemProfil.dauerText(max(0, e.timeIntervalSinceNow))) }
        return t.joined(separator: " · ")
    }
}

private struct MentalitaetSeite: View {
    @State private var tools = HandyTools.shared
    @State private var spieler = MentalSpieler.shared
    @State private var reiter: Int64?
    @State private var ablage = ToolEntwuerfe.shared
    @State private var loeschen: MentalSatz?
    @State private var reiterLoeschen = false
    @State private var probt = false
    private let akzent = ToolsAnsicht.Tool.mentalitaet.akzent

    var body: some View {
        let hier = tools.mentalReiter.first { $0.id == reiter } ?? tools.mentalReiter.first
        let alle = tools.mentalSaetze ?? []
        let liste = alle.filter { $0.reiter == hier?.id }
        VStack(alignment: .leading, spacing: 14) {
            FlussLayout(abstand: 8) {
                ForEach(tools.mentalReiter) { r in WahlKapsel(titel: "\(r.name) (\(alle.filter { $0.reiter == r.id }.count))", aktiv: r == hier) { reiter = r.id } }
                Menu {
                    Button("Neuer Reiter …") { if ablage.texte["m:reiter"] == nil { ablage.texte["m:reiter"] = .init() } }
                    if let hier { Button("„\(hier.name)“ löschen …", role: .destructive) { reiterLoeschen = true }.disabled(tools.mentalReiter.count < 2) }
                } label: { Image(systemName: "ellipsis.circle").font(.system(size: 16)).foregroundStyle(Farbe.text2) }
                .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize().accessibilityLabel("Reiter verwalten")
            }
            ToolStatus(geladen: tools.mentalSaetze != nil, werkzeug: "mentalitaet") { await tools.ladeDaten() }
            if ablage.texte["m:reiter"] != nil {
                ToolZeile {
                    ToolFormular(schluessel: "m:reiter", eins: "Name des Reiters, z. B. Sport", speichern: "Anlegen") { w in
                        let vorher = reiter
                        aendere("mentalitaet_reiter", ["aktion": "anlegen", "name": w.eins], "m:reiter") { if reiter == vorher, let n = tools.mentalReiter.first(where: { $0.name == w.eins }) { reiter = n.id } }
                    }
                }
            }
            if spieler.quelle != nil { MentalLeiste() } else if let hier, !alle.isEmpty {
                HStack(spacing: 10) {
                    KapselKnopf(symbol: "speaker.wave.2.fill", titel: "„\(hier.name)“ vorlesen", hervorgehoben: true) { spieler.starten(.reiter(hier.id)) }.disabled(liste.isEmpty)
                    KapselKnopf(symbol: "shuffle", titel: "Zufall über alle") { spieler.starten(.zufall) }
                }
            }
            if !spieler.hinweis.isEmpty { Text(spieler.hinweis).font(.jarvis(13)).foregroundStyle(Farbe.warnung) }
            if tools.mentalSaetze != nil { regler }
            if let hier {
                if ablage.texte["m:neu"] != nil {
                    ToolZeile {
                        ToolFormular(schluessel: "m:neu", eins: "Mentaler Satz …", einsMehrzeilig: true, speichern: "Anlegen") { w in
                            aendere("mentalitaet_satz", ["aktion": "anlegen", "text": w.eins, "ziel_reiter": hier.name], "m:neu")
                        }
                    }
                } else { KapselKnopf(symbol: "plus", titel: "Neuer Satz") { ablage.texte["m:neu"] = .init() } }
                if liste.isEmpty { Text("In diesem Reiter sind noch keine Sätze.").font(.jarvis(14)).foregroundStyle(Farbe.text2) }
            }
            ForEach(Array(liste.enumerated()), id: \.element.id) { i, s in zeile(s, i, liste.count, hier) }
        }
        .task { await tools.ladeDaten() }
        .onDisappear { tools.melde(""); spieler.hinweis = "" }
        .alert("Satz löschen?", isPresented: Binding(get: { loeschen != nil }, set: { if !$0 { loeschen = nil } }), presenting: loeschen) { s in
            Button("Löschen", role: .destructive) { satz(s, ["aktion": "loeschen"]) }
            Button("Abbrechen", role: .cancel) {}
        } message: { s in Text("„\(s.text)“ verschwindet auch auf Handy und Tablet.") }
        .alert("Reiter löschen?", isPresented: $reiterLoeschen) {
            Button("Löschen", role: .destructive) { if let hier { aendere("mentalitaet_reiter", ["aktion": "loeschen", "name": hier.name]) { if reiter == hier.id { reiter = nil } } } }
            Button("Abbrechen", role: .cancel) {}
        } message: { Text(liste.isEmpty ? "„\(hier?.name ?? "")“ ist leer." : "„\(hier?.name ?? "")“ verschwindet samt \(liste.count) \(liste.count == 1 ? "Satz" : "Sätzen"), auch auf Handy und Tablet.") }
    }

    @ViewBuilder private func zeile(_ s: MentalSatz, _ i: Int, _ anzahl: Int, _ hier: MentalReiter?) -> some View {
        let form = "m:\(s.id)", aktiv = spieler.quelle != nil && spieler.schritt?.satz == s.id
        ToolZeile {
            if ablage.texte[form] != nil {
                ToolFormular(schluessel: form, eins: "Mentaler Satz …", einsMehrzeilig: true, speichern: "Speichern") { w in
                    if w.eins == s.text { ablage.texte[form] = nil } else { satz(s, ["aktion": "aendern", "text": w.eins], form) }
                }
            } else {
                Text(s.text).font(.jarvis(16, aktiv ? .semibold : .medium)).foregroundStyle(Farbe.text).lineSpacing(3).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 14) {
                    Menu("\(s.wiederholungen)× wiederholen") { ForEach(1...10, id: \.self) { n in Button("\(n)×") { satz(s, ["aktion": "wiederholungen", "wiederholungen": n]) }.disabled(n == s.wiederholungen) } }
                        .menuStyle(.button).buttonStyle(.plain).font(.jarvis(12.5)).foregroundStyle(Farbe.text2).fixedSize()
                    let andere = tools.mentalReiter.filter { $0 != hier }
                    if !andere.isEmpty {
                        Menu("Anderer Reiter …") {
                            Section("Verschieben nach") { ForEach(andere) { r in Button(r.name) { satz(s, ["aktion": "verschieben", "ziel_reiter": r.name]) } } }
                            Section("Kopieren nach") { ForEach(andere) { r in Button(r.name) { satz(s, ["aktion": "kopieren", "ziel_reiter": r.name]) } } }
                        }
                        .menuStyle(.button).buttonStyle(.plain).font(.jarvis(12.5)).foregroundStyle(Farbe.text2).fixedSize()
                    }
                    Spacer()
                    HStack(spacing: 8) {
                        RundKnopf(symbol: "arrow.up", hilfe: "Nach oben", groesse: 32) { satz(s, ["aktion": "position", "position": "\(i)"]) }.disabled(i == 0)
                        RundKnopf(symbol: "arrow.down", hilfe: "Nach unten", groesse: 32) { satz(s, ["aktion": "position", "position": "\(i + 2)"]) }.disabled(i == anzahl - 1)
                        RundKnopf(symbol: "pencil", hilfe: "Bearbeiten", groesse: 32) { ablage.texte[form] = .init(eins: s.text) }
                        RundKnopf(symbol: "trash", hilfe: "Löschen", groesse: 32) { loeschen = s }
                    }
                }
                .disabled(tools.arbeitet)
            }
        }
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(akzent.opacity(aktiv ? 0.16 : 0)))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(aktiv ? akzent.opacity(0.8) : .clear, lineWidth: 1.5))
        .animation(.easeInOut(duration: 0.3), value: aktiv)
    }

    private var regler: some View {
        ToolZeile {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 260), spacing: 24, alignment: .top)], alignment: .leading, spacing: 12) {
                stufe("Pause zwischen Sätzen", "\(tools.mentalPause) s", $tools.mentalPause, 3...30, "mentalitaet_pause_sekunden")
                VStack(alignment: .leading, spacing: 4) {
                    stufe("Lautstärke", "\(tools.mentalLautstaerke) %", $tools.mentalLautstaerke, 0...100, "mentalitaet_lautstaerke") { spieler.lautstaerkeAnwenden() }
                    if spieler.quelle == nil || spieler.pausiert {
                        Button(probt ? "Hörprobe läuft …" : "Hörprobe") { probt = true; Task { await spieler.probe(); probt = false } }.buttonStyle(.plain).font(.jarvis(12)).foregroundStyle(Farbe.haupt).disabled(probt)
                    }
                }
                VStack(alignment: .leading, spacing: 4) {
                    stufe("Sleep-Timer", tools.mentalSleep ? "\(tools.mentalSleepMinuten) min" : "aus", $tools.mentalSleepMinuten, 1...120, "mentalitaet_sleep_minuten").disabled(!tools.mentalSleep)
                    Toggle("Vorlesen von selbst beenden", isOn: Binding(get: { tools.mentalSleep }, set: { tools.mentalSleep = $0; tools.stelle("mentalitaet_sleep_timer", $0 ? "an" : "aus") }))
                        .toggleStyle(.switch).controlSize(.small).tint(akzent).font(.jarvis(12))
                }
            }
        }
    }
    private func stufe(_ titel: String, _ stand: String, _ wert: Binding<Int>, _ bereich: ClosedRange<Double>, _ kennung: String, _ sofort: @escaping () -> Void = {}) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack { Text(titel).font(.jarvis(12.5)).foregroundStyle(Farbe.text2); Spacer(); Text(stand).font(.system(size: 12, design: .monospaced)).foregroundStyle(Farbe.text) }
            Slider(value: Binding(get: { Double(wert.wrappedValue) }, set: { v in
                let n = Int(v.rounded())
                guard n != wert.wrappedValue else { return }
                wert.wrappedValue = n; sofort(); tools.stelle(kennung, "\(n)")
            }), in: bereich).tint(akzent).accessibilityLabel(titel)
        }
    }

    private func satz(_ s: MentalSatz, _ a: JSONObjekt, _ formular: String? = nil) { aendere("mentalitaet_satz", a.merging(["satz_id": "\(s.id)"]) { x, _ in x }, formular) }
    private func aendere(_ werkzeug: String, _ a: JSONObjekt, _ formular: String? = nil, _ fertig: @escaping () -> Void = {}) {
        ablage.aendere(werkzeug, a, formular, danach: { await tools.ladeDaten() }, fertig: fertig)
    }
}

// MARK: - Veränderungen

private struct VeraenderungenSeite: View {
    @State private var tools = HandyTools.shared
    @State private var reiter = Veraenderung.Reiter.aktuell
    @State private var ablage = ToolEntwuerfe.shared
    @State private var loeschen: Veraenderung?
    private static let felder = ("Kurz, höchstens sieben Wörter", "Was genau ändert sich und warum?")

    var body: some View {
        let alle = tools.veraenderungen ?? []
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 8) {
                ForEach(Veraenderung.Reiter.allCases) { r in WahlKapsel(titel: "\(r.rawValue) (\(alle.filter { $0.reiter == r }.count))", aktiv: reiter == r) { reiter = r } }
                Spacer()
                if ablage.texte["v:neu"] == nil { KapselKnopf(symbol: "plus", titel: "Neue Veränderung") { ablage.texte["v:neu"] = .init() } }
            }
            ToolStatus(geladen: tools.veraenderungen != nil, werkzeug: "veraenderung") { await tools.ladeVeraenderungen() }
            if ablage.texte["v:neu"] != nil {
                ToolZeile {
                    ToolFormular(schluessel: "v:neu", eins: Self.felder.0, zwei: Self.felder.1, speichern: "Festhalten") { w in
                        let vorher = reiter
                        aendere(["aktion": "anlegen", "titel": w.eins, "beschreibung": w.zwei], "v:neu") { if reiter == vorher { reiter = .offen } }
                    }
                }
            }
            let hier = alle.filter { $0.reiter == reiter }
            if tools.veraenderungen != nil, hier.isEmpty { Text(leer).font(.jarvis(14)).foregroundStyle(Farbe.text2).padding(.vertical, 8) }
            ForEach(hier) { v in
                let form = "v:\(v.id)"
                ToolZeile {
                    if ablage.texte[form] != nil {
                        ToolFormular(schluessel: form, eins: Self.felder.0, zwei: Self.felder.1, speichern: "Speichern") { w in
                            var a: JSONObjekt = ["aktion": "aendern", "veraenderung": v.id, "titel": w.eins]
                            // Ein leerer Text gilt am Handy als „nicht angegeben“: Das Leeren braucht den eigenen Schalter.
                            if !w.zwei.isEmpty { a["beschreibung"] = w.zwei } else if !v.beschreibung.isEmpty { a["beschreibung_leeren"] = true }
                            aendere(a, form)
                        }
                    } else {
                        HStack(alignment: .firstTextBaseline) {
                            Text(v.titel).font(.jarvis(16, .semibold)).textSelection(.enabled)
                            Spacer()
                            Text("seit \(v.seit)").font(.system(size: 11, design: .monospaced)).foregroundStyle(Farbe.text2)
                        }
                        if !v.beschreibung.isEmpty { Text(v.beschreibung).font(.jarvis(14)).foregroundStyle(Farbe.text2).lineSpacing(3).textSelection(.enabled).fixedSize(horizontal: false, vertical: true) }
                        HStack(spacing: 8) {
                            switch v.reiter {
                            case .offen: KapselKnopf(symbol: "checkmark", titel: "Annehmen", hervorgehoben: true) { aktion("annehmen", v) }
                            case .aktuell:
                                KapselKnopf(symbol: "checkmark.circle", titel: "Erledigt") { aktion("erledigt", v) }
                                KapselKnopf(symbol: "arrow.uturn.left", titel: "Zurück nach Offen") { aktion("offen", v) }
                            case .erledigt: KapselKnopf(symbol: "arrow.uturn.left", titel: "Zurückholen") { aktion("zurueck", v) }
                            }
                            Spacer()
                            RundKnopf(symbol: "pencil", hilfe: "Bearbeiten", groesse: 32) { ablage.texte[form] = .init(eins: v.titel, zwei: v.beschreibung) }
                            RundKnopf(symbol: "trash", hilfe: "Löschen", groesse: 32) { loeschen = v }
                        }
                        .disabled(tools.arbeitet)
                    }
                }
            }
        }
        .task { await tools.ladeVeraenderungen() }
        .onDisappear { tools.melde("") }
        .alert("Veränderung löschen?", isPresented: Binding(get: { loeschen != nil }, set: { if !$0 { loeschen = nil } }), presenting: loeschen) { v in
            Button("Löschen", role: .destructive) { aktion("loeschen", v) }
            Button("Abbrechen", role: .cancel) {}
        } message: { v in Text("„\(v.titel)“ verschwindet auch auf Handy und Tablet.") }
    }

    private var leer: String {
        switch reiter {
        case .aktuell: return "Gerade setzt du keine Veränderung um."
        case .offen: return "Nichts offen. Sag Jarvis „Nimm unter Veränderungen auf …“ oder leg hier eine an."
        case .erledigt: return "Noch nichts erledigt."
        }
    }
    private func aktion(_ a: String, _ v: Veraenderung) { aendere(["aktion": a, "veraenderung": v.id]) }
    private func aendere(_ a: JSONObjekt, _ formular: String? = nil, _ fertig: @escaping () -> Void = {}) {
        ablage.aendere("veraenderung", a, formular, danach: { await tools.ladeVeraenderungen() }, fertig: fertig)
    }
}

// MARK: - Entscheidungen

private struct EntscheidungenSeite: View {
    @State private var tools = HandyTools.shared
    @State private var reiter: String?
    @State private var ablage = ToolEntwuerfe.shared
    @State private var loeschen: EntscheidungEintrag?
    @State private var reiterLoeschen = false
    private static let felder = ("Ich …", "Warum? Hintergründe, Abwägungen")

    var body: some View {
        let hier = reiter.flatMap { tools.reiter.contains($0) ? $0 : nil } ?? tools.reiter.first ?? ""
        let alle = tools.entscheidungen ?? []
        let liste = alle.filter { $0.reiter == hier }
        VStack(alignment: .leading, spacing: 14) {
            FlussLayout(abstand: 8) {
                ForEach(tools.reiter, id: \.self) { r in WahlKapsel(titel: "\(r) (\(alle.filter { $0.reiter == r }.count))", aktiv: r == hier) { reiter = r } }
                Menu {
                    Button("Neuer Reiter …") { if ablage.texte["e:reiter"] == nil { ablage.texte["e:reiter"] = .init() } }
                    if !hier.isEmpty {
                        Button("„\(hier)“ umbenennen …") { ablage.texte["e:reiter:" + hier] = .init(eins: hier) }
                        Button("„\(hier)“ löschen …", role: .destructive) { reiterLoeschen = true }.disabled(tools.reiter.count < 2)
                    }
                } label: { Image(systemName: "ellipsis.circle").font(.system(size: 16)).foregroundStyle(Farbe.text2) }
                .menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize().accessibilityLabel("Reiter verwalten")
            }
            ToolStatus(geladen: tools.entscheidungen != nil, werkzeug: "entscheidung") { await tools.ladeEntscheidungen() }
            if ablage.texte["e:reiter"] != nil { reiterZeile("e:reiter", nil) }
            if ablage.texte["e:reiter:" + hier] != nil { reiterZeile("e:reiter:" + hier, hier) }
            if ablage.texte["e:neu"] != nil {
                ToolZeile {
                    ToolFormular(schluessel: "e:neu", eins: Self.felder.0, zwei: Self.felder.1, einsMehrzeilig: true, speichern: "Festhalten") { w in
                        var a: JSONObjekt = ["satz": w.eins, "begruendung": w.zwei]
                        if !hier.isEmpty { a["reiter"] = hier }
                        aendere("entscheidung_anlegen", a, "e:neu")
                    }
                }
            } else { KapselKnopf(symbol: "plus", titel: "Neue Entscheidung") { ablage.texte["e:neu"] = .init() } }
            if tools.entscheidungen != nil, liste.isEmpty { Text("Hier steht noch keine Entscheidung. Sag Jarvis „Ich habe mich entschieden, …“ oder leg eine an.").font(.jarvis(14)).foregroundStyle(Farbe.text2) }
            ForEach(Array(liste.enumerated()), id: \.element.id) { i, e in
                let form = "e:\(e.id)"
                ToolZeile {
                    if ablage.texte[form] != nil {
                        ToolFormular(schluessel: form, eins: Self.felder.0, zwei: Self.felder.1, einsMehrzeilig: true, speichern: "Speichern") { speichere(e, $0, form) }
                    } else {
                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                            Text(e.satz.isEmpty ? "Noch ohne Satz" : e.satz).font(.jarvis(16, .semibold)).foregroundStyle(e.satz.isEmpty ? Farbe.text3 : Farbe.text).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
                            Spacer()
                            Text(e.datum).font(.system(size: 11, design: .monospaced)).foregroundStyle(Farbe.text2)
                        }
                        if !e.begruendung.isEmpty { Text(e.begruendung).font(.jarvis(14)).foregroundStyle(Farbe.text2).lineSpacing(3).textSelection(.enabled).fixedSize(horizontal: false, vertical: true) }
                        HStack(spacing: 8) {
                            if tools.reiter.count > 1 {
                                Menu("Verschieben nach …") { ForEach(tools.reiter.filter { $0 != hier }, id: \.self) { r in Button(r) { aendere("entscheidung_aendern", ["id": e.id, "reiter": r]) } } }
                                    .menuStyle(.button).buttonStyle(.plain).font(.jarvis(12.5)).foregroundStyle(Farbe.text2).fixedSize()
                            }
                            Spacer()
                            RundKnopf(symbol: "arrow.up", hilfe: "Nach oben", groesse: 32) { aendere("entscheidung_aendern", ["id": e.id, "platz": "\(i)"]) }.disabled(i == 0)
                            RundKnopf(symbol: "arrow.down", hilfe: "Nach unten", groesse: 32) { aendere("entscheidung_aendern", ["id": e.id, "platz": "\(i + 2)"]) }.disabled(i == liste.count - 1)
                            RundKnopf(symbol: "pencil", hilfe: "Bearbeiten", groesse: 32) { ablage.texte[form] = .init(eins: e.satz, zwei: e.begruendung) }
                            RundKnopf(symbol: "trash", hilfe: "Löschen", groesse: 32) { loeschen = e }
                        }
                        .disabled(tools.arbeitet)
                    }
                }
            }
        }
        .task { await tools.ladeEntscheidungen() }
        .onDisappear { tools.melde("") }
        .alert("Entscheidung löschen?", isPresented: Binding(get: { loeschen != nil }, set: { if !$0 { loeschen = nil } }), presenting: loeschen) { e in
            Button("Löschen", role: .destructive) { aendere("entscheidung_aendern", ["id": e.id, "loeschen": "ja"]) }
            Button("Abbrechen", role: .cancel) {}
        } message: { e in Text("„\(e.satz)“ verschwindet samt Begründung, auch auf Handy und Tablet.") }
        .alert("Reiter löschen?", isPresented: $reiterLoeschen) {
            Button("Löschen", role: .destructive) { aendere("entscheidung_reiter_loeschen", ["reiter": hier]) { if reiter == hier { reiter = nil } } }
            Button("Abbrechen", role: .cancel) {}
        } message: { Text(liste.isEmpty ? "„\(hier)“ ist leer." : "„\(hier)“ verschwindet samt \(liste.count) \(liste.count == 1 ? "Entscheidung" : "Entscheidungen") darin.") }
    }

    private func aendere(_ werkzeug: String, _ a: JSONObjekt, _ formular: String? = nil, _ fertig: @escaping () -> Void = {}) {
        ablage.aendere(werkzeug, a, formular, danach: { await tools.ladeEntscheidungen() }, fertig: fertig)
    }
    /// Nur Geändertes geht hin: Eine geleerte Begründung braucht eine eigene Angabe.
    private func speichere(_ e: EntscheidungEintrag, _ w: ToolEntwuerfe.Eingabe, _ form: String) {
        var a: JSONObjekt = ["id": e.id]
        if w.eins != e.satz { a["satz"] = w.eins }
        if w.zwei != e.begruendung { if w.zwei.isEmpty { a["leeren"] = "begruendung" } else { a["begruendung"] = w.zwei } }
        guard a.count > 1 else { ablage.texte[form] = nil; return }
        aendere("entscheidung_aendern", a, form)
    }
    /// `alt` = nil legt einen Reiter an, sonst bekommt dieser einen neuen Namen.
    private func reiterZeile(_ form: String, _ alt: String?) -> some View {
        ToolZeile {
            ToolFormular(schluessel: form, eins: "Name des Reiters", speichern: alt == nil ? "Anlegen" : "Umbenennen") { w in
                let vorher = reiter
                aendere(alt == nil ? "entscheidung_reiter_anlegen" : "entscheidung_reiter_umbenennen", alt.map { ["reiter": $0, "neuer_name": w.eins] } ?? ["name": w.eins], form) { if reiter == vorher { reiter = w.eins } }
            }
        }
    }
}
