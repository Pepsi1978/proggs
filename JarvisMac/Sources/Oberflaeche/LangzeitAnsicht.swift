import SwiftUI

/// Was die Ansicht „Langzeitgedächtnis“ gerade zeigt. Außerhalb der Ansicht, damit die Sprache sie steuern kann und angefangene Änderungen einen Wechsel überleben.
@MainActor @Observable
final class GedaechtnisStand {
    static let shared = GedaechtnisStand()
    enum Reiter: String, CaseIterable, Identifiable {
        case eintraege, fragen, verlauf
        var id: String { rawValue }
        var titel: String {
            switch self {
            case .eintraege: return "Einträge"
            case .fragen: return "Fragen"
            case .verlauf: return "Zuletzt geändert"
            }
        }
    }
    struct Entwurf: Equatable {
        var titel: String
        var text: String
        /// Fassung, auf der der Entwurf beruht, und ihr Text.
        var grundlage: String
        var vorlage: String
    }

    var reiter = Reiter.eintraege
    var sortierung = GedaechtnisSortierung.aktualitaet
    var pfad: [String] = []
    var suche = ""
    var zoom: CGFloat = 1
    var offen: String?
    var entwuerfe: [String: Entwurf] = [:]
    /// Was der Server zu einer Löschung sagt; der gelöschte Eintrag selbst kann es nicht mehr zeigen.
    var hinweis = ""
    /// Per Sprache gewünscht, während die Ansicht noch zu war: gilt für dieses eine Öffnen.
    @ObservationIgnored private var gewuenscht = false
    @ObservationIgnored private(set) var sichtbar = false

    /// Jedes Öffnen beginnt mit Aktualität und allen Einträgen; nur ein angefangener Entwurf bleibt offen.
    func geoeffnet() {
        sichtbar = true
        if !gewuenscht { grundzustand() }
        gewuenscht = false
    }
    func geschlossen() { sichtbar = false; hinweis = "" }
    /// Die Sprache stellt gleich etwas ein: War die Ansicht zu, zählt nicht, was beim letzten Mal ausgewählt war.
    func vorbereiten() { if !sichtbar { grundzustand() } }
    private func grundzustand() {
        sortierung = .aktualitaet; pfad = []; suche = ""; reiter = .eintraege
        if let o = offen, entwuerfe[o] == nil { offen = nil }
    }

    /// Die Sprache öffnet die Ansicht mit einem bestimmten Bild.
    func zeige() {
        if AppSteuerung.shared.bereich != .gedaechtnis || !sichtbar { gewuenscht = true }
        AppSteuerung.shared.bereich = .gedaechtnis
        AppSteuerung.shared.fensterZeigen()
    }

    static let zoomBereich: ClosedRange<CGFloat> = 1...1.35
    func zoome(auf wert: CGFloat) { zoom = min(max(wert, Self.zoomBereich.lowerBound), Self.zoomBereich.upperBound) }
}

/// Die 13 Farben des Gedächtnis-Spektrums aus Cortex. Sie sind der Code der Kategorien, deshalb in Hell und Dunkel gleich.
enum SpektrumFarben {
    static let alle: [Color] = [0x7B7BF5, 0x4FD1B0, 0xF08A5A, 0xF2698E, 0x5AB0F2, 0xF2B65A, 0xB68CF5, 0x3FD0D6, 0xE25555, 0x9BD05A, 0x5A7BF2, 0xF25AC0, 0xD0C45A].map {
        Color(red: Double(($0 >> 16) & 0xFF) / 255, green: Double(($0 >> 8) & 0xFF) / 255, blue: Double($0 & 0xFF) / 255)
    }
    static func farbe(_ i: Int) -> Color { alle[i % alle.count] }
    /// Farbe je Hauptkategorie nach ihrem Platz: Balken, Liste und die Marken an den Einträgen zeigen dieselbe.
    static func zuordnung(_ posten: [GedaechtnisPosten]) -> [String: Color] {
        Dictionary(posten.enumerated().map { ($1.id, farbe($0)) }, uniquingKeysWith: { a, _ in a })
    }
}

/// Zeitpunkte aus Cortex (ISO, UTC) so, wie Frank sie liest.
enum GedaechtnisZeit {
    private nonisolated(unsafe) static let genau: ISO8601DateFormatter = { let f = ISO8601DateFormatter(); f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]; return f }()
    private nonisolated(unsafe) static let einfach = ISO8601DateFormatter()
    private static func f(_ muster: String) -> DateFormatter { let f = DateFormatter(); f.locale = Locale(identifier: "de_DE"); f.timeZone = TimeZone(identifier: "Europe/Berlin"); f.dateFormat = muster; return f }
    private static let uhr = f("HH:mm"), tag = f("d. MMM, HH:mm"), jahr = f("dd.MM.yyyy"), voll = f("dd.MM.yyyy, HH:mm 'Uhr'")
    static func datum(_ iso: String) -> Date? { genau.date(from: iso) ?? einfach.date(from: iso) }
    @MainActor static func kurz(_ iso: String) -> String {
        guard let d = datum(iso) else { return String(iso.prefix(10)) }
        if Calendar.current.isDateInToday(d) { return "heute, " + uhr.string(from: d) }
        if Calendar.current.isDateInYesterday(d) { return "gestern, " + uhr.string(from: d) }
        return Calendar.current.isDate(d, equalTo: Date(), toGranularity: .year) ? tag.string(from: d) : jahr.string(from: d)
    }
    @MainActor static func lang(_ iso: String) -> String { datum(iso).map { voll.string(from: $0) } ?? iso }
    @MainActor static func lang(_ d: Date) -> String { voll.string(from: d) }
}

/// Marken und Knöpfe, die umbrechen, wenn die Zeile voll ist.
struct FlussLayout: Layout {
    var abstand: CGFloat = 7
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let z = zeilen(proposal.width ?? .infinity, subviews)
        return CGSize(width: proposal.width ?? z.map(\.breite).max() ?? 0, height: z.map(\.hoehe).reduce(0, +) + abstand * CGFloat(max(0, z.count - 1)))
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for z in zeilen(bounds.width, subviews) {
            var x = bounds.minX
            for i in z.teile {
                let g = subviews[i].sizeThatFits(ProposedViewSize(width: bounds.width, height: nil))
                subviews[i].place(at: CGPoint(x: x, y: y + (z.hoehe - g.height) / 2), proposal: ProposedViewSize(width: min(g.width, bounds.width), height: g.height))
                x += g.width + abstand
            }
            y += z.hoehe + abstand
        }
    }
    private func zeilen(_ breite: CGFloat, _ s: Subviews) -> [(teile: [Int], breite: CGFloat, hoehe: CGFloat)] {
        var aus: [(teile: [Int], breite: CGFloat, hoehe: CGFloat)] = []
        for i in s.indices {
            let g = s[i].sizeThatFits(ProposedViewSize(width: breite.isFinite ? breite : nil, height: nil))
            if var l = aus.last, l.breite + abstand + g.width <= breite {
                l.teile.append(i); l.breite += abstand + g.width; l.hoehe = max(l.hoehe, g.height)
                aus[aus.count - 1] = l
            } else { aus.append(([i], g.width, g.height)) }
        }
        return aus
    }
}

/// Eine Kapsel wie die Sortierknöpfe in Cortex: aktiv mit Punkt und getönt.
struct WahlKapsel: View {
    let titel: String
    let aktiv: Bool
    let aktion: () -> Void
    var body: some View {
        Button(action: aktion) {
            HStack(spacing: 6) {
                if aktiv { Circle().fill(Farbe.haupt).frame(width: 6, height: 6) }
                Text(titel).font(.jarvis(12, .semibold)).foregroundStyle(aktiv ? Farbe.haupt : Farbe.text2).lineLimit(1)
            }
            .padding(.horizontal, 12).frame(height: 30)
            .background(Capsule().fill(aktiv ? Farbe.haupt.opacity(0.18) : .clear))
            .overlay(Capsule().strokeBorder(aktiv ? Farbe.haupt.opacity(0.55) : Farbe.linie))
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(aktiv ? .isSelected : [])
    }
}

/// Bereich „Langzeitgedächtnis“: die Dashboard-Ansicht der Cortex-App in den Farben von Jarvis, dazu die Fragen und der Verlauf wie am Handy.
struct LangzeitAnsicht: View {
    @State private var stand = GedaechtnisStand.shared
    @State private var bestand = GedaechtnisBestand.shared

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                ForEach(GedaechtnisStand.Reiter.allCases) { r in
                    WahlKapsel(titel: r == .fragen && bestand.fragenOffen > 0 ? "Fragen (\(bestand.fragenOffen))" : r.titel, aktiv: stand.reiter == r) { stand.reiter = r }
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 28).padding(.top, 20).padding(.bottom, 10)
            if !stand.hinweis.isEmpty {
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    Text(stand.hinweis).font(.jarvis(13)).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                    Button { stand.hinweis = "" } label: { Image(systemName: "xmark").foregroundStyle(Farbe.text2) }.buttonStyle(.plain).help("Ausblenden").accessibilityLabel("Hinweis ausblenden")
                }
                .padding(12).background(RoundedRectangle(cornerRadius: 12).fill(Farbe.gruen.opacity(0.13))).overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Farbe.gruen.opacity(0.3)))
                .padding(.horizontal, 28).padding(.bottom, 10)
            }
            switch stand.reiter {
            case .eintraege:
                ZStack {
                    // Die Liste bleibt darunter stehen: Nach dem Schließen eines Eintrags ist Frank wieder genau dort, wo er war.
                    SpektrumSeite().opacity(stand.offen == nil ? 1 : 0).disabled(stand.offen != nil).accessibilityHidden(stand.offen != nil)
                    if let id = stand.offen { EintragSeite(id: id).id(id) }
                }
            case .fragen: FragenSeite()
            case .verlauf: VerlaufSeite()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background { zoomTasten }
        .onAppear { stand.geoeffnet() }
        .onDisappear { stand.geschlossen() }
        .task {
            await bestand.auffrischen()
            await bestand.fragenZaehlen()
            // Solange die Ansicht offen ist, erscheint Neues aus anderen Apps nach höchstens 15 Sekunden. Unverändert ist das eine winzige Nachfrage.
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(15))
                guard !Task.isCancelled else { return }
                if AppSteuerung.shared.appVorn { await bestand.auffrischen() }
            }
        }
    }

    private var zoomTasten: some View {
        Group {
            Button("") { stand.zoome(auf: stand.zoom + 0.07) }.keyboardShortcut("+", modifiers: .command)
            Button("") { stand.zoome(auf: stand.zoom + 0.07) }.keyboardShortcut("=", modifiers: .command)
            Button("") { stand.zoome(auf: stand.zoom - 0.07) }.keyboardShortcut("-", modifiers: .command)
        }
        .opacity(0).frame(width: 0, height: 0).accessibilityHidden(true)
    }
}

// MARK: - Spektrum, Suche und Liste

private struct SpektrumSeite: View {
    @State private var stand = GedaechtnisStand.shared
    @State private var bestand = GedaechtnisBestand.shared

    var body: some View {
        let koepfe = bestand.posten(unter: [], stand.sortierung)
        let farben = SpektrumFarben.zuordnung(koepfe)
        let gesucht = !stand.suche.trimmingCharacters(in: .whitespaces).isEmpty
        // Menge und Alphabet ordnen die Kategorien; die vollständige Liste gehört zur Aktualität.
        let zeigeListe = gesucht || !stand.pfad.isEmpty || stand.sortierung == .aktualitaet
        let liste = zeigeListe ? bestand.treffer(unter: stand.pfad, suche: stand.suche) : []
        ScrollViewReader { rolle in
            ScrollView {
                LazyVStack(spacing: 14) {
                    SpektrumKarte(koepfe: koepfe, farben: farben).id("oben")
                    suchfeld
                    if zeigeListe && liste.isEmpty && bestand.geladen {
                        VStack(spacing: 8) {
                            Image(systemName: "magnifyingglass").font(.system(size: 26)).foregroundStyle(Farbe.text3)
                            Text("Nichts gefunden.").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                        }
                        .frame(maxWidth: .infinity).padding(.vertical, 30)
                    }
                    ForEach(liste) { e in EintragKarte(e: e, farben: farben) { stand.offen = e.id } }
                }
                .frame(maxWidth: 1040)
                .padding(.horizontal, 28).padding(.bottom, 32)
                .frame(maxWidth: .infinity)
            }
            .onChange(of: stand.pfad) { _, _ in rolle.scrollTo("oben", anchor: .top) }
            .onChange(of: stand.sortierung) { _, _ in rolle.scrollTo("oben", anchor: .top) }
        }
    }

    private var suchfeld: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").foregroundStyle(Farbe.text3)
            TextField("Gedächtnis durchsuchen", text: $stand.suche).textFieldStyle(.plain).font(.jarvis(14))
            if !stand.suche.isEmpty {
                Button { stand.suche = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Farbe.text3) }.buttonStyle(.plain).help("Suche leeren")
            }
        }
        .padding(.horizontal, 14).frame(height: 44)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Farbe.glas(0.05)))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(Farbe.linie))
    }
}

/// Zählt beim ersten Erscheinen und bei jeder Änderung weich auf die echte Zahl. Eigene Ansicht: Nur die Ziffern zeichnen sich dabei neu.
private struct ZaehlZahl: View, Animatable {
    var wert: Double
    var animatableData: Double { get { wert } set { wert = newValue } }
    var body: some View {
        Text(Int(wert.rounded()).formatted(.number.locale(Locale(identifier: "de_DE"))))
            .font(.system(size: 46, weight: .semibold, design: .rounded)).monospacedDigit().foregroundStyle(Farbe.text)
    }
}

private struct SpektrumKarte: View {
    let koepfe: [GedaechtnisPosten]
    let farben: [String: Color]
    @State private var stand = GedaechtnisStand.shared
    @State private var bestand = GedaechtnisBestand.shared
    @State private var gezaehlt = 0.0
    @State private var zoomBeginn: CGFloat?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("GEDÄCHTNIS-SPEKTRUM").font(.system(size: 11, weight: .medium, design: .monospaced)).tracking(2).foregroundStyle(Farbe.text2)
            HStack(alignment: .lastTextBaseline, spacing: 9) {
                if bestand.geladen {
                    ZaehlZahl(wert: gezaehlt).accessibilityLabel("\(bestand.eintraege.count)")
                    Text(bestand.eintraege.count == 1 ? "EINTRAG" : "EINTRÄGE").font(.system(size: 11, weight: .medium, design: .monospaced)).tracking(1.5).foregroundStyle(Farbe.text2)
                } else if bestand.fehler.isEmpty { ProgressView().controlSize(.small).padding(.vertical, 18) } else {
                    Text("Cortex ist gerade nicht erreichbar: \(bestand.fehler)").font(.jarvis(14)).foregroundStyle(Farbe.text2).padding(.vertical, 12)
                    KapselKnopf(symbol: "arrow.clockwise", titel: "Erneut versuchen") { Task { await bestand.auffrischen() } }
                }
                Spacer()
            }
            .padding(.vertical, 4)
            // Eine Zahl aus dem Zwischenspeicher gibt sich nie als frisch aus.
            if bestand.geladen, !bestand.fehler.isEmpty {
                Text("Cortex ist gerade nicht erreichbar. Gezeigt wird der Stand \(bestand.bestaetigt.map { "vom " + GedaechtnisZeit.lang($0) } ?? "von vorhin").")
                    .font(.jarvis(12)).foregroundStyle(Farbe.warnung).padding(.bottom, 4)
            }
            HStack(spacing: 8) {
                Text("SORTIERUNG").font(.system(size: 10, weight: .medium, design: .monospaced)).tracking(1.4).foregroundStyle(Farbe.text2)
                ForEach(GedaechtnisSortierung.allCases) { s in
                    WahlKapsel(titel: s.titel, aktiv: stand.sortierung == s) { withAnimation(.easeOut(duration: 0.2)) { stand.sortierung = s } }
                }
            }
            .padding(.top, 6).padding(.bottom, 13)
            balken
            if !stand.pfad.isEmpty { brotkrumen.padding(.top, 12) }
            kategorienListe.padding(.top, 14)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            // Als Auflage, nicht im Stapel: Sonst machte der Lichtschein die Fläche einer kurzen Karte größer als die Karte.
            RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Farbe.glas(0.05)).overlay(alignment: .topTrailing) {
                RadialGradient(colors: [Farbe.haupt.opacity(0.20), .clear], center: .center, startRadius: 0, endRadius: 150).frame(width: 300, height: 300).offset(x: 60, y: -110)
            }
            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Farbe.linie))
        .onAppear { zaehle() }
        .onChange(of: bestand.eintraege.count) { _, _ in zaehle() }
        .onChange(of: bestand.geladen) { _, _ in zaehle() }
    }

    private func zaehle() { withAnimation(.timingCurve(0.22, 0.61, 0.36, 1, duration: 1.1)) { gezaehlt = Double(bestand.eintraege.count) } }

    private func waehle(_ name: String, tiefe: Int) {
        withAnimation(.easeOut(duration: 0.2)) {
            let neu = Array(stand.pfad.prefix(tiefe)) + [name]
            // Noch einmal auf die gewählte Hauptkategorie im Balken: zurück zu allen.
            stand.pfad = tiefe == 0 && stand.pfad.count == 1 && stand.pfad.map(GedaechtnisBestand.schluessel) == neu.map(GedaechtnisBestand.schluessel) ? [] : neu
        }
    }

    private var balken: some View {
        let summe = CGFloat(max(1, koepfe.reduce(0) { $0 + $1.anzahl }))
        let gewaehlt = stand.pfad.first.map(GedaechtnisBestand.schluessel)
        return GeometryReader { g in
            let platz = max(0, g.size.width - 2 * CGFloat(max(0, koepfe.count - 1)))
            HStack(spacing: 2) {
                ForEach(koepfe) { k in
                    let farbe = farben[k.id] ?? Farbe.text3
                    RoundedRectangle(cornerRadius: 4, style: .continuous)
                        .fill(LinearGradient(colors: [farbe, farbe.opacity(0.72)], startPoint: .top, endPoint: .bottom))
                        .opacity(gewaehlt == nil || gewaehlt == k.id ? 1 : 0.25)
                        .frame(width: platz * CGFloat(k.anzahl) / summe)
                        .contentShape(Rectangle())
                        .onTapGesture { waehle(k.name, tiefe: 0) }
                        .help("\(k.name): \(k.anzahl)")
                        .accessibilityElement().accessibilityLabel("\(k.name), \(k.anzahl)").accessibilityAddTraits(.isButton)
                }
            }
        }
        .frame(height: 16)
        .background(Farbe.glas(0.05))
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }

    private var brotkrumen: some View {
        HStack(spacing: 5) {
            krume("Alle", aktiv: false) { withAnimation(.easeOut(duration: 0.2)) { stand.pfad = [] } }
            ForEach(Array(stand.pfad.enumerated()), id: \.offset) { i, name in
                Text("›").font(.jarvis(13)).foregroundStyle(Farbe.text3)
                krume(Self.anzeige(name), aktiv: i == stand.pfad.count - 1) { stand.pfad = Array(stand.pfad.prefix(i + 1)) }
            }
            Text("(\(bestand.treffer(unter: stand.pfad, suche: "").count))").font(.jarvis(13)).foregroundStyle(Farbe.text2)
            Spacer()
            Button { withAnimation(.easeOut(duration: 0.2)) { stand.pfad = [] } } label: { Label("Alle Einträge", systemImage: "xmark").font(.jarvis(12, .semibold)).foregroundStyle(Farbe.text2) }
                .buttonStyle(.plain).keyboardShortcut(.cancelAction)
        }
    }

    private func krume(_ t: String, aktiv: Bool, _ aktion: @escaping () -> Void) -> some View {
        Button(action: aktion) { Text(t).font(.jarvis(13, aktiv ? .bold : .semibold)).foregroundStyle(aktiv ? Farbe.text : Farbe.haupt).contentShape(Rectangle()) }.buttonStyle(.plain)
    }

    /// Hauptkategorien, nach einer Auswahl nur noch ihre Unterkategorien. Am breiten Fenster in Spalten, damit die Einträge nicht weit nach unten rutschen.
    @ViewBuilder private var kategorienListe: some View {
        let unten = stand.pfad.isEmpty ? koepfe : bestand.posten(unter: stand.pfad, stand.sortierung)
        let z = stand.zoom
        if !unten.isEmpty {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 230 * z), spacing: 18)], alignment: .leading, spacing: z) {
                ForEach(Array(unten.enumerated()), id: \.element.id) { i, k in
                    KategorieZeile(name: Self.anzeige(k.name), anzahl: k.anzahl, farbe: stand.pfad.isEmpty ? farben[k.id] ?? SpektrumFarben.farbe(i) : SpektrumFarben.farbe(i), zoom: z) {
                        waehle(k.name, tiefe: stand.pfad.count)
                    }
                }
            }
            .contentShape(Rectangle())
            .simultaneousGesture(MagnifyGesture()
                .onChanged { w in
                    let beginn = zoomBeginn ?? stand.zoom
                    zoomBeginn = beginn
                    stand.zoome(auf: beginn * w.magnification)
                }
                .onEnded { _ in zoomBeginn = nil })
        }
    }

    /// Wie in Cortex mit großem Anfangsbuchstaben.
    static func anzeige(_ k: String) -> String { k.prefix(1).uppercased() + k.dropFirst() }
}

private struct KategorieZeile: View {
    let name: String
    let anzahl: Int
    let farbe: Color
    let zoom: CGFloat
    let aktion: () -> Void
    @State private var schwebt = false
    var body: some View {
        Button(action: aktion) {
            HStack(spacing: 10) {
                RoundedRectangle(cornerRadius: 3 * zoom, style: .continuous).fill(farbe).frame(width: 11 * zoom, height: 11 * zoom)
                Text(name).font(.jarvis(13.5 * zoom)).foregroundStyle(Farbe.text).lineLimit(1)
                Spacer(minLength: 6)
                Text("\(anzahl)").font(.system(size: 12 * zoom, design: .monospaced)).foregroundStyle(Farbe.text2)
            }
            .padding(.vertical, 7 * zoom).padding(.horizontal, 6)
            .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(Farbe.glas(schwebt ? 0.06 : 0)))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { schwebt = $0 }
    }
}

/// Farbige Marke einer Kategorie, wie an den Karten in Cortex.
private struct KategorieMarke: View {
    let name: String
    let farbe: Color
    var entfernen: (() -> Void)?
    var body: some View {
        HStack(spacing: 6) {
            Circle().fill(farbe).frame(width: 7, height: 7)
            Text(name).font(.jarvis(12, .semibold)).foregroundStyle(farbe).lineLimit(1)
            if let entfernen {
                Button(action: entfernen) { Image(systemName: "xmark").font(.system(size: 9, weight: .bold)).foregroundStyle(farbe).frame(width: 16, height: 16).contentShape(Rectangle()) }
                    .buttonStyle(.plain).help("Kategorie \(name) wegnehmen").accessibilityLabel("Kategorie \(name) wegnehmen")
            }
        }
        .padding(.horizontal, 9).padding(.vertical, entfernen == nil ? 3 : 4)
        .background(RoundedRectangle(cornerRadius: 7, style: .continuous).fill(farbe.opacity(0.14)))
    }
    static func farbe(_ k: String, _ farben: [String: Color]) -> Color { farben[GedaechtnisBestand.schluessel(GedaechtnisBestand.teile(k).first ?? "")] ?? Farbe.text2 }
}

private struct EintragKarte: View {
    let e: GedaechtnisEintrag
    let farben: [String: Color]
    let aktion: () -> Void
    @State private var schwebt = false
    var body: some View {
        Button(action: aktion) {
            VStack(alignment: .leading, spacing: 7) {
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    Text(e.anzeigeTitel.isEmpty ? "Ohne Titel" : e.anzeigeTitel).font(.jarvis(15.5, .semibold)).foregroundStyle(Farbe.text).lineLimit(1)
                    Spacer(minLength: 8)
                    Text(GedaechtnisZeit.kurz(e.geaendert)).font(.system(size: 11, design: .monospaced)).foregroundStyle(Farbe.text2).lineLimit(1)
                }
                FlussLayout(abstand: 6) {
                    ForEach(e.kategorien.isEmpty ? [GedaechtnisBestand.ohneKategorie] : e.kategorien, id: \.self) { k in
                        KategorieMarke(name: SpektrumKarte.anzeige(GedaechtnisBestand.teile(k).last ?? k), farbe: KategorieMarke.farbe(k, farben))
                    }
                }
                if !e.anriss.isEmpty { Text(e.anriss).font(.jarvis(13)).foregroundStyle(Farbe.text2).lineSpacing(3).lineLimit(2).multilineTextAlignment(.leading) }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Farbe.glas(schwebt ? 0.08 : 0.045)))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Farbe.linie))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { schwebt = $0 }
    }
}

// MARK: - Ein Eintrag

/// Der Eintrag, wie ihn der Server gerade kennt. `fassung` schützt vor gleichzeitigen Änderungen, `fest` gleicht Entropie Reductor ab.
private struct VollerEintrag {
    let id, titel, text, fassung, angelegt, inhaltAm: String
    let kategorien, fest: [String]
    let ausApp: Bool
    init(_ j: JSONObjekt) {
        func t(_ k: String) -> String { j[k] as? String ?? "" }
        id = t("id"); titel = t("titel"); text = t("text"); fassung = t("geaendert"); angelegt = t("angelegt")
        inhaltAm = t("inhalt_am").isEmpty ? t("geaendert") : t("inhalt_am")
        kategorien = j["kategorien"] as? [String] ?? []; fest = j["fest"] as? [String] ?? []; ausApp = j["aus_app"] as? Bool ?? false
    }
}

private struct ZeitEreignis: Identifiable {
    let id: Int
    let wort, wann, art, quelle, anlass, weg, dazu, titelVorher, hinweis: String
    let kategorien: [String]
    init(_ nr: Int, _ j: JSONObjekt) {
        func t(_ k: String) -> String { j[k] as? String ?? "" }
        id = nr; wort = t("wort"); wann = t("wann"); art = t("art"); quelle = t("quelle"); anlass = t("anlass"); weg = t("weg"); dazu = t("dazu"); titelVorher = t("titel_vorher"); hinweis = t("hinweis")
        kategorien = j["kategorien"] as? [String] ?? []
    }
}

private struct EintragSeite: View {
    let id: String
    @State private var stand = GedaechtnisStand.shared
    @State private var bestand = GedaechtnisBestand.shared
    @State private var voll: VollerEintrag?
    @State private var ereignisse: [ZeitEreignis]?
    @State private var fruehere: [JSONObjekt] = []
    @State private var fehler = ""
    @State private var meldung = ""
    @State private var meldungSchlecht = false
    @State private var arbeitet = false
    @State private var waehlen = false
    @State private var loeschen = false
    @State private var verwerfen = false
    @State private var abgleichFrage: String?

    private var entwurf: GedaechtnisStand.Entwurf? { stand.entwuerfe[id] }
    private var titelFest: Bool { voll.map { $0.ausApp || !$0.fest.isEmpty } ?? true }

    var body: some View {
        // Bis der Server antwortet, steht der gespeicherte Text schon da; bearbeiten lässt er sich erst mit der echten Fassung.
        let vorrat = bestand.eintraege.first { $0.id == id }
        let farben = SpektrumFarben.zuordnung(bestand.posten(unter: [], stand.sortierung))
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .top, spacing: 12) {
                    Button { zurueck() } label: { Label("Alle Einträge", systemImage: "chevron.left").font(.jarvis(13, .semibold)).foregroundStyle(Farbe.haupt) }
                        .buttonStyle(.plain).keyboardShortcut(.cancelAction)
                    Spacer()
                }
                if !meldung.isEmpty { hinweis(meldung, farbe: meldungSchlecht ? Farbe.warnung : Farbe.gruen) }
                if voll == nil, vorrat == nil {
                    if fehler.isEmpty { ProgressView().controlSize(.small).frame(maxWidth: .infinity).padding(40) } else {
                        Text("Der Eintrag lässt sich gerade nicht öffnen: \(fehler)").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                        KapselKnopf(symbol: "arrow.clockwise", titel: "Erneut versuchen") { Task { await lade() } }
                    }
                } else {
                    let titel = voll?.titel ?? vorrat?.titel ?? "", text = voll?.text ?? vorrat?.text ?? "", kategorien = voll?.kategorien ?? vorrat?.kategorien ?? []
                    marken(kategorien, farben)
                    if entwurf != nil, !titelFest {
                        TextField("Titel", text: feld(\.titel)).textFieldStyle(.plain).font(.jarvis(21, .semibold)).disabled(arbeitet)
                            .padding(13).background(RoundedRectangle(cornerRadius: 14).fill(Farbe.tiefe(0.25))).overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(Farbe.haupt))
                    } else { Text(GedaechtnisEintrag.ohneKennung(titel)).font(.jarvis(23, .semibold)).textSelection(.enabled) }
                    let angelegt = voll?.angelegt ?? vorrat?.angelegt ?? "", geaendert = voll?.inhaltAm ?? vorrat?.geaendert ?? ""
                    Text("Angelegt \(GedaechtnisZeit.lang(angelegt))" + (geaendert.prefix(19) > angelegt.prefix(19) ? " · Inhalt vom \(GedaechtnisZeit.lang(geaendert))" : ""))
                        .font(.system(size: 12, design: .monospaced)).foregroundStyle(Farbe.text2)
                    if let v = voll, titelFest {
                        Text("Diesen Eintrag gleicht Entropie Reductor ab. Titel und \(v.fest.isEmpty ? "Herkunft" : v.fest.map { "„\($0)“" }.joined(separator: ", ")) bleiben deshalb. Änderst du ihn später dort, ersetzt das den Text hier.")
                            .font(.jarvis(12.5)).foregroundStyle(Farbe.text3).fixedSize(horizontal: false, vertical: true)
                    }
                    if voll == nil, !fehler.isEmpty { hinweis("Bearbeiten geht gerade nicht: \(fehler)", farbe: Farbe.warnung) }
                    if let v = voll, let w = entwurf, w.grundlage != v.fassung { fremdeFassung(v) }
                    knoepfe
                    if entwurf != nil {
                        TextEditor(text: feld(\.text)).font(.jarvis(15)).lineSpacing(4).scrollContentBackground(.hidden).disabled(arbeitet)
                            .frame(minHeight: 300).padding(12)
                            .background(RoundedRectangle(cornerRadius: 16).fill(Farbe.tiefe(0.25))).overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(Farbe.haupt))
                    } else {
                        Text(text).font(.jarvis(15)).lineSpacing(5).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading).padding(16)
                            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Farbe.glas(0.045))).overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Farbe.linie))
                    }
                    zeitstrahl
                }
            }
            .frame(maxWidth: 860, alignment: .leading)
            .padding(.horizontal, 28).padding(.bottom, 40)
            .frame(maxWidth: .infinity)
        }
        .task { await lade() }
        // Neuer Stand aus einer anderen App: den offenen Eintrag gleich mit nachziehen, der Entwurf bleibt.
        .onChange(of: vorrat) { alt, _ in if alt != nil, !arbeitet { Task { await lade() } } }
        .alert("Eintrag löschen?", isPresented: $loeschen) {
            Button("Löschen", role: .destructive) { loescheJetzt() }
            Button("Abbrechen", role: .cancel) {}
        } message: { Text("„\(GedaechtnisEintrag.ohneKennung(voll?.titel ?? vorrat?.titel ?? ""))“ verschwindet aus dem Langzeitgedächtnis\(voll?.fest.isEmpty ?? true ? "" : " und aus Entropie Reductor"). Zurückholen kannst du ihn unter „Zuletzt geändert“.") }
        .alert("Änderungen verwerfen?", isPresented: $verwerfen) {
            Button("Verwerfen", role: .destructive) { stand.entwuerfe[id] = nil }
            Button("Weiter bearbeiten", role: .cancel) {}
        } message: { Text("Was du an diesem Eintrag geschrieben hast, ist noch nicht gespeichert.") }
        .alert("Auch in Entropie Reductor?", isPresented: Binding(get: { abgleichFrage != nil }, set: { if !$0 { abgleichFrage = nil } }), presenting: abgleichFrage) { k in
            Button("Hinzufügen") { ordne(hinzu: [k]) }
            Button("Abbrechen", role: .cancel) {}
        } message: { k in Text("„\(k)“ gleicht Entropie Reductor ab: Der Eintrag erscheint dann auch dort, und Titel und diese Kategorie bleiben hier fest. Rückgängig geht das nur unter „Zuletzt geändert“.") }
    }

    private func feld(_ k: WritableKeyPath<GedaechtnisStand.Entwurf, String>) -> Binding<String> {
        Binding(get: { stand.entwuerfe[id]?[keyPath: k] ?? "" }, set: { stand.entwuerfe[id]?[keyPath: k] = $0 })
    }

    private func hinweis(_ t: String, farbe: Color) -> some View {
        Text(t).font(.jarvis(13)).foregroundStyle(Farbe.text).fixedSize(horizontal: false, vertical: true).textSelection(.enabled)
            .frame(maxWidth: .infinity, alignment: .leading).padding(12)
            .background(RoundedRectangle(cornerRadius: 12).fill(farbe.opacity(0.13))).overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(farbe.opacity(0.3)))
    }

    private func marken(_ kategorien: [String], _ farben: [String: Color]) -> some View {
        FlussLayout(abstand: 7) {
            ForEach(kategorien, id: \.self) { k in
                let weg = voll != nil && kategorien.count > 1 && !(voll?.fest.contains(k) ?? true)
                KategorieMarke(name: k, farbe: KategorieMarke.farbe(k, farben), entfernen: weg ? { ordne(weg: [k]) } : nil)
            }
            Button { waehlen = true } label: {
                Label("Kategorie", systemImage: "plus").font(.jarvis(12, .semibold)).foregroundStyle(Farbe.text2)
                    .padding(.horizontal, 10).padding(.vertical, 4).background(RoundedRectangle(cornerRadius: 7).fill(Farbe.glas(0.06))).contentShape(Rectangle())
            }
            .buttonStyle(.plain).disabled(voll == nil || arbeitet)
            .popover(isPresented: $waehlen, arrowEdge: .bottom) {
                KategorieWahl(schon: kategorien) { k, abgleich in waehlen = false; if abgleich { abgleichFrage = k } else { ordne(hinzu: [k]) } }
            }
        }
    }

    private func fremdeFassung(_ v: VollerEintrag) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Der Eintrag wurde inzwischen woanders geändert. Jetzt gespeichert ist:").font(.jarvis(14, .semibold))
            Text(v.text).font(.jarvis(13)).foregroundStyle(Farbe.text2).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(14)
        .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.rot.opacity(0.10))).overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(Farbe.rot.opacity(0.3)))
    }

    private var knoepfe: some View {
        HStack(spacing: 10) {
            if let w = entwurf {
                let fremd = voll.map { $0.fassung != w.grundlage } ?? false
                KapselKnopf(symbol: "xmark", titel: "Abbrechen") { abbrechen() }.disabled(arbeitet)
                KapselKnopf(symbol: "checkmark", titel: arbeitet ? "Wird gespeichert …" : fremd ? "Meine Fassung speichern" : "Speichern", hervorgehoben: true) { speichere(fremd) }
                    .disabled(arbeitet || voll == nil || w.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || (!titelFest && w.titel.trimmingCharacters(in: .whitespaces).isEmpty))
                    .keyboardShortcut("s", modifiers: .command)
            } else {
                KapselKnopf(symbol: "pencil", titel: "Bearbeiten") {
                    if let v = voll { meldung = ""; stand.entwuerfe[id] = .init(titel: v.titel, text: v.text, grundlage: v.fassung, vorlage: v.text) }
                }
                .disabled(voll == nil || arbeitet)
                KapselKnopf(symbol: "trash", titel: "Löschen") { loeschen = true }.disabled(voll == nil || arbeitet || (voll?.ausApp ?? true))
                    .help(voll?.ausApp == true ? "Der Eintrag kommt aus Entropie Reductor und wird dort gelöscht" : "In den Papierkorb legen")
            }
            if arbeitet { ProgressView().controlSize(.small) }
        }
    }

    private var zeitstrahl: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("ZEITSTRAHL").font(.system(size: 11, weight: .medium, design: .monospaced)).tracking(2).foregroundStyle(Farbe.text2)
            if let ereignisse {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(ereignisse) { x in
                        HStack(alignment: .top, spacing: 12) {
                            VStack(spacing: 0) {
                                Circle().fill(x.art == "kategorien" || x.art == "umbenannt" ? Farbe.text3 : Farbe.haupt).frame(width: 9, height: 9).padding(.top, 5)
                                if x.id < ereignisse.count - 1 { Rectangle().fill(Farbe.linie).frame(width: 1).frame(maxHeight: .infinity) }
                            }
                            .frame(width: 9)
                            VStack(alignment: .leading, spacing: 4) {
                                HStack(alignment: .firstTextBaseline, spacing: 8) {
                                    Text(x.wort.prefix(1).uppercased() + x.wort.dropFirst()).font(.jarvis(14, .semibold))
                                    Text(x.wann + (x.quelle.isEmpty ? "" : " · \(x.quelle)")).font(.jarvis(12)).foregroundStyle(Farbe.text2)
                                }
                                if x.art == "umbenannt" { Text("Hieß vorher „\(GedaechtnisEintrag.ohneKennung(x.titelVorher))“").font(.jarvis(13)).foregroundStyle(Farbe.text2) }
                                if x.art == "kategorien" { Text(x.kategorien.joined(separator: " · ")).font(.jarvis(13)).foregroundStyle(Farbe.text2) }
                                if !x.weg.isEmpty { Text(x.weg).font(.jarvis(13)).strikethrough().foregroundStyle(Farbe.text3).fixedSize(horizontal: false, vertical: true) }
                                if !x.dazu.isEmpty { Text(x.dazu).font(.jarvis(13)).foregroundStyle(Farbe.gruen).fixedSize(horizontal: false, vertical: true) }
                                if !x.hinweis.isEmpty { Text(x.hinweis).font(.jarvis(12)).foregroundStyle(Farbe.text3) }
                            }
                            .textSelection(.enabled).padding(.bottom, 14)
                        }
                    }
                    ForEach(Array(fruehere.enumerated()), id: \.offset) { _, f in
                        Text("Früher gab es unter diesem Titel einen anderen Eintrag: angelegt \(GedaechtnisZeit.lang(f["angelegt"] as? String ?? "")), gelöscht \(GedaechtnisZeit.lang(f["geloescht"] as? String ?? "")).")
                            .font(.jarvis(12)).foregroundStyle(Farbe.text3)
                    }
                }
            } else if fehler.isEmpty { ProgressView().controlSize(.small) } else { Text("Der Zeitstrahl ist gerade nicht erreichbar.").font(.jarvis(13)).foregroundStyle(Farbe.text2) }
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(16)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Farbe.glas(0.03))).overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Farbe.linie))
    }

    // MARK: Laden und Ändern

    private func lade() async {
        do {
            async let e = Cortex.rufe("eintrag", ["id": id], sekunden: 20)
            async let z = try? Cortex.rufe("zeitstrahl", ["id": id], sekunden: 20)
            uebernimm(VollerEintrag(try await e))
            fehler = ""
            if let j = await z {
                ereignisse = (j["ereignisse"] as? [JSONObjekt] ?? []).enumerated().map { ZeitEreignis($0, $1) }
                fruehere = j["fruehere"] as? [JSONObjekt] ?? []
            } else if ereignisse == nil { ereignisse = [] }
        } catch {
            if Task.isCancelled { return }
            fehler = error.localizedDescription
            // Woanders gelöscht oder umbenannt: den alten Stand nicht weiter als bearbeitbar zeigen.
            if case Cortex.Fehler.abgelehnt = error, bestand.eintraege.first(where: { $0.id == id }) == nil { voll = nil }
        }
    }

    /// Ist der Text derselbe wie die Vorlage des Entwurfs (nur Kategorien geändert), bleibt der Entwurf ohne Nachfrage speicherbar.
    private func uebernimm(_ n: VollerEintrag) {
        voll = n
        if stand.entwuerfe[id]?.vorlage == n.text { stand.entwuerfe[id]?.grundlage = n.fassung }
    }

    /// Läuft weiter, wenn Frank die Ansicht verlässt: Der Server ändert trotzdem, und Liste und Zahlen müssen es danach zeigen.
    private func los(_ tun: @escaping @MainActor () async throws -> Void) {
        guard !arbeitet else { return }
        arbeitet = true; meldung = ""; meldungSchlecht = false
        Task {
            do { try await tun() } catch {
                meldungSchlecht = true
                if case Cortex.Fehler.offen = error { meldung = "Der Server hat nicht rechtzeitig geantwortet. Hier steht der neu geladene Stand." } else { meldung = "Nicht übernommen: \(error.localizedDescription)" }
                await lade()
            }
            await bestand.nachAenderung()
            arbeitet = false
        }
    }

    private func ordne(hinzu: [String] = [], weg: [String] = []) {
        los {
            let j = try await Cortex.aendere("einordnen", ["id": id, "hinzu": hinzu, "weg": weg, "aehnlich": false])
            uebernimm(VollerEintrag(j))
            meldung = (j["hinweise"] as? [String] ?? []).joined(separator: " ")
            await lade()
        }
    }

    private func speichere(_ fremd: Bool) {
        guard let w = entwurf, let v = voll else { return }
        los {
            let j = try await Cortex.aendere("bearbeiten", ["id": id, "stand": fremd ? v.fassung : w.grundlage, "titel": titelFest ? v.titel : w.titel,
                                                            "text": w.text.trimmingCharacters(in: .whitespacesAndNewlines)])
            let n = VollerEintrag(j)
            stand.entwuerfe[id] = nil
            let hinweise = (j["hinweise"] as? [String] ?? []).joined(separator: " ")
            await bestand.nachAenderung()
            // Ein neuer Titel gibt dem Eintrag eine neue Kennung.
            if n.id != id, stand.offen == id { stand.offen = n.id; return }
            uebernimm(n)
            meldung = hinweise.isEmpty ? "Gespeichert. Der alte Stand steht im Zeitstrahl." : hinweise
            await lade()
        }
    }

    private func loescheJetzt() {
        los {
            let j = try await Cortex.aendere("loeschen", ["ids": [id]])
            let weg = j["geloescht"] as? [String] ?? [], grund = (j["nicht"] as? [String] ?? []) + (j["offen"] as? [String] ?? [])
            guard !weg.isEmpty else { throw Cortex.Fehler.abgelehnt(grund.isEmpty ? "Der Eintrag steht noch da." : grund.joined(separator: " ")) }
            stand.entwuerfe[id] = nil
            if stand.sichtbar { stand.hinweis = (j["hinweise"] as? [String] ?? []).joined(separator: " ") }
            await bestand.nachAenderung()
            if stand.offen == id { stand.offen = nil }
        }
    }

    private func abbrechen() {
        guard let w = entwurf else { return }
        if w.text != w.vorlage || w.titel != (voll?.titel ?? w.titel) { verwerfen = true } else { stand.entwuerfe[id] = nil }
    }
    private func zurueck() {
        if entwurf == nil { stand.offen = nil } else if !arbeitet { abbrechen() }
    }
}

/// Vorhandene Kategorie wählen oder eine neue anlegen. Beim Tippen zeigt die Liste Ähnliches, damit keine zweite Schreibweise entsteht.
private struct KategorieWahl: View {
    let schon: [String]
    let nimm: (String, Bool) -> Void
    @State private var alle: [(name: String, anzahl: Int, abgleich: Bool)]?
    @State private var fehler = false
    @State private var name = ""
    var body: some View {
        let neu = name.trimmingCharacters(in: .whitespaces)
        let passend = (alle ?? []).filter { w in !schon.contains { $0.caseInsensitiveCompare(w.name) == .orderedSame } && (neu.isEmpty || w.name.localizedCaseInsensitiveContains(neu)) }
        VStack(alignment: .leading, spacing: 8) {
            TextField("Suchen oder neu anlegen", text: $name).textFieldStyle(.roundedBorder).font(.jarvis(13))
                .onSubmit { if let w = passend.first(where: { $0.name.caseInsensitiveCompare(neu) == .orderedSame }) { nimm(w.name, w.abgleich) } else if !neu.isEmpty, alle != nil { nimm(String(neu.prefix(120)), false) } }
            if alle == nil { Text(fehler ? "Die Kategorien sind gerade nicht erreichbar." : "Wird geladen …").font(.jarvis(13)).foregroundStyle(Farbe.text2).padding(.vertical, 6) }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if !neu.isEmpty, let alle, !alle.contains(where: { $0.name.caseInsensitiveCompare(neu) == .orderedSame }) {
                        zeile { nimm(String(neu.prefix(120)), false) } inhalt: { Label("„\(neu)“ neu anlegen", systemImage: "plus").font(.jarvis(13, .semibold)); Spacer() }
                    }
                    ForEach(passend, id: \.name) { w in
                        zeile { nimm(w.name, w.abgleich) } inhalt: {
                            Text(w.name).font(.jarvis(13)); Spacer(); Text("\(w.anzahl)").font(.system(size: 12, design: .monospaced)).foregroundStyle(Farbe.text2)
                        }
                    }
                }
            }
            .frame(height: 300)
        }
        .padding(14).frame(width: 300)
        .foregroundStyle(Farbe.text)
        .task {
            do {
                let j = try await Cortex.rufe("kategorien", nil, sekunden: 15)
                alle = (j["kategorien"] as? [JSONObjekt] ?? []).filter { $0["waehlbar"] as? Bool ?? true }.map { ($0["name"] as? String ?? "", $0["anzahl"] as? Int ?? 0, $0["abgleich"] as? Bool ?? false) }
            } catch { fehler = true }
        }
    }
    private func zeile<I: View>(_ aktion: @escaping () -> Void, @ViewBuilder inhalt: () -> I) -> some View {
        Button(action: aktion) { HStack { inhalt() }.padding(.horizontal, 8).frame(height: 32).contentShape(Rectangle()) }.buttonStyle(.plain)
    }
}

// MARK: - Fragen von Cortex

private struct FragenSeite: View {
    private struct Frage: Identifiable { let id, frage, hintergrund: String; let optionen: [String] }
    @State private var fragen: [Frage]?
    @State private var fehler = ""
    @State private var zuletzt = ""
    @State private var meldung = ""
    @State private var arbeitet = false
    @State private var eigen = ""

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if !zuletzt.isEmpty { Text("✓ \(zuletzt)").font(.jarvis(13)).foregroundStyle(Farbe.gruen) }
                if !meldung.isEmpty { Text(meldung).font(.jarvis(13)).foregroundStyle(Farbe.warnung) }
                if let q = fragen?.first {
                    Text(q.frage).font(.jarvis(20, .semibold)).fixedSize(horizontal: false, vertical: true)
                    if !q.hintergrund.isEmpty { Text(q.hintergrund).font(.jarvis(13)).foregroundStyle(Farbe.text2).textSelection(.enabled).fixedSize(horizontal: false, vertical: true) }
                    ForEach(Array(q.optionen.enumerated()), id: \.offset) { i, o in
                        Button { antworte(q, ["option": i]) } label: {
                            Text(o).font(.jarvis(15, .medium)).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 16).padding(.vertical, 13)
                                .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Farbe.haupt.opacity(0.10))).overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Farbe.haupt.opacity(0.3)))
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain).disabled(arbeitet)
                    }
                    TextField("Oder in deinen Worten …", text: $eigen, axis: .vertical).textFieldStyle(.plain).font(.jarvis(14)).lineLimit(1...6)
                        .padding(12).background(RoundedRectangle(cornerRadius: 12).fill(Farbe.glas(0.05))).overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Farbe.linie))
                    HStack(spacing: 10) {
                        KapselKnopf(symbol: "clock", titel: "Später") { antworte(q, ["spaeter": true]) }
                        KapselKnopf(symbol: "paperplane.fill", titel: arbeitet ? "Wird übernommen …" : "Senden", hervorgehoben: !leer) { antworte(q, ["text": eigen.trimmingCharacters(in: .whitespacesAndNewlines)]) }.disabled(leer)
                        if let n = fragen?.count, n > 1 { Text("Noch \(n - 1) danach").font(.jarvis(12)).foregroundStyle(Farbe.text3) }
                    }
                    .disabled(arbeitet)
                } else if fragen != nil {
                    Text("Keine offenen Fragen").font(.jarvis(20, .semibold))
                    Text("Cortex meldet sich hier, wenn etwas unklar ist, zum Beispiel ob ein altes Vorhaben noch gilt. Alles andere pflegt es selbst.").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                } else if fehler.isEmpty { ProgressView().controlSize(.small).frame(maxWidth: .infinity).padding(40) } else {
                    Text("Cortex ist gerade nicht erreichbar: \(fehler)").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                    KapselKnopf(symbol: "arrow.clockwise", titel: "Erneut versuchen") { Task { await lade() } }
                }
            }
            .frame(maxWidth: 720, alignment: .leading).padding(.horizontal, 28).padding(.vertical, 8).padding(.bottom, 32).frame(maxWidth: .infinity)
        }
        .task { await lade() }
    }

    private var leer: Bool { eigen.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    private func lade() async {
        do {
            let j = try await Cortex.rufe("fragen", nil, sekunden: 20)
            let l = (j["fragen"] as? [JSONObjekt] ?? []).map { Frage(id: $0["id"] as? String ?? "", frage: $0["frage"] as? String ?? "", hintergrund: $0["hintergrund"] as? String ?? "", optionen: $0["optionen"] as? [String] ?? []) }
            fragen = l; fehler = ""; GedaechtnisBestand.shared.setzeFragen(l.count)
        } catch { if !Task.isCancelled { fehler = error.localizedDescription } }
    }

    /// Eine Frage verschwindet erst, wenn der Server die Antwort bestätigt hat.
    private func antworte(_ q: Frage, _ angaben: JSONObjekt) {
        guard !arbeitet else { return }
        arbeitet = true; meldung = ""
        Task {
            do {
                let j = try await Cortex.aendere("antwort", angaben.merging(["id": q.id]) { a, _ in a })
                zuletzt = j["ergebnis"] as? String ?? "Übernommen."
                eigen = ""
                fragen?.removeAll { $0.id == q.id }
                GedaechtnisBestand.shared.setzeFragen(fragen?.count ?? 0)
                await GedaechtnisBestand.shared.nachAenderung()
            } catch {
                if case Cortex.Fehler.offen = error { meldung = "Der Server hat nicht rechtzeitig geantwortet. Ich lade den Stand neu."; await lade() } else { meldung = "Nicht übernommen: \(error.localizedDescription)" }
            }
            arbeitet = false
        }
    }
}

// MARK: - Zuletzt geändert

private struct VerlaufSeite: View {
    private struct Aenderung: Identifiable { let id, zeit, art, titel, vorher, nachher, anlass, quelle: String; let zurueck: Bool }
    @State private var verlauf: [Aenderung]?
    @State private var fehler = ""
    @State private var meldung = ""
    @State private var arbeitet = ""
    @State private var auf: Set<String> = []
    private static let art = ["neu": "Neu gemerkt", "ersetzt": "Auf neuem Stand", "ergaenzt": "Ergänzt", "geaendert": "Geändert", "umbenannt": "Umbenannt", "zusammengelegt": "Zusammengelegt",
                              "entfernt": "Entfernt", "wiederhergestellt": "Wiederhergestellt", "eingeordnet": "Kategorien geändert"]

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                if !meldung.isEmpty { Text(meldung).font(.jarvis(13)).foregroundStyle(Farbe.text).padding(.vertical, 4) }
                if let verlauf {
                    if verlauf.isEmpty { Text("Noch nichts geändert. Erzählst du Jarvis etwas Bleibendes über dich, steht es ein paar Minuten nach dem Gespräch hier.").font(.jarvis(14)).foregroundStyle(Farbe.text2) }
                    ForEach(verlauf) { a in karte(a) }
                } else if fehler.isEmpty { ProgressView().controlSize(.small).frame(maxWidth: .infinity).padding(40) } else {
                    Text("Cortex ist gerade nicht erreichbar: \(fehler)").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                    KapselKnopf(symbol: "arrow.clockwise", titel: "Erneut versuchen") { Task { await lade() } }
                }
            }
            .frame(maxWidth: 860).padding(.horizontal, 28).padding(.vertical, 8).padding(.bottom, 32).frame(maxWidth: .infinity)
        }
        .task { await lade() }
    }

    private func karte(_ a: Aenderung) -> some View {
        let offen = auf.contains(a.id)
        return VStack(alignment: .leading, spacing: 5) {
            HStack {
                Text(a.zurueck ? "Zurückgenommen" : Self.art[a.art] ?? a.art).font(.jarvis(12, .semibold)).foregroundStyle(a.zurueck ? Farbe.text3 : a.art == "entfernt" ? Farbe.rot : Farbe.gruen)
                Spacer()
                Text(GedaechtnisZeit.kurz(a.zeit)).font(.system(size: 11, design: .monospaced)).foregroundStyle(Farbe.text2)
            }
            Text(GedaechtnisEintrag.ohneKennung(a.titel)).font(.jarvis(15, .semibold)).strikethrough(a.zurueck)
            let text = a.nachher.isEmpty ? a.vorher : a.nachher
            if !text.isEmpty { Text(text).font(.jarvis(13)).foregroundStyle(Farbe.text2).lineLimit(offen ? nil : 3).multilineTextAlignment(.leading) }
            if offen {
                if !a.vorher.isEmpty, !a.nachher.isEmpty { Text("Vorher: \(a.vorher)").font(.jarvis(12.5)).foregroundStyle(Farbe.text3) }
                let woher = [a.anlass, a.quelle].filter { !$0.isEmpty }
                if !woher.isEmpty { Text((woher.count == 2 && woher[0] == woher[1] ? [woher[0]] : woher).joined(separator: " · ")).font(.jarvis(12.5)).foregroundStyle(Farbe.text3) }
                if !a.zurueck { KapselKnopf(symbol: "arrow.uturn.backward", titel: arbeitet == a.id ? "Wird zurückgenommen …" : "Zurücknehmen") { zurueck(a) }.disabled(!arbeitet.isEmpty).padding(.top, 4) }
            }
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Farbe.glas(0.045))).overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Farbe.linie))
        .contentShape(Rectangle())
        .onTapGesture { if offen { auf.remove(a.id) } else { auf.insert(a.id) } }
    }

    private func lade() async {
        do {
            let j = try await Cortex.rufe("verlauf", nil, sekunden: 20)
            verlauf = (j["verlauf"] as? [JSONObjekt] ?? []).filter { $0["art"] as? String != "kategorien" }.map { x in
                func t(_ k: String) -> String { x[k] as? String ?? "" }
                return Aenderung(id: t("id"), zeit: t("zeit"), art: t("art"), titel: t("titel"), vorher: t("vorher"), nachher: t("nachher"), anlass: t("anlass"), quelle: t("quelle"), zurueck: x["zurueck"] as? Bool ?? false)
            }
            fehler = ""
        } catch { if !Task.isCancelled { fehler = error.localizedDescription } }
    }

    private func zurueck(_ a: Aenderung) {
        guard arbeitet.isEmpty else { return }
        arbeitet = a.id; meldung = ""
        Task {
            do { meldung = try await Cortex.aendere("zurueck", ["id": a.id])["ergebnis"] as? String ?? "" } catch {
                if case Cortex.Fehler.offen = error { meldung = "Der Server hat nicht rechtzeitig geantwortet. Hier steht der neu geladene Stand." } else { meldung = "Nicht zurückgenommen: \(error.localizedDescription)" }
            }
            await lade()
            await GedaechtnisBestand.shared.nachAenderung()
            arbeitet = ""
        }
    }
}
