import AppKit
import Observation
import SwiftUI

/// Dynamisches Design: entstehende Oberflächen je Antwort (Nachrichten-id), bis ihr Endlayout an der Nachricht hängt. Nur im
/// Speicher, nie gespeichert.
@MainActor @Observable
final class A2uiGestaltung {
    static let shared = A2uiGestaltung()
    var entwuerfe: [UUID: A2uiEntwurf] = [:]

    /// Die entstehende Oberfläche zu einer Antwort (nil = keine oder ohne Layout geendet).
    func entwurf(zu id: UUID) -> A2uiEntwurf? { entwuerfe[id].flatMap { $0.ohneLayout ? nil : $0 } }
}

/// Eine Antwort im dynamischen Design: oben die geprüfte Darstellung, darunter aufklappbar der vollständige Text (derselbe wie im
/// klassischen Design; Kopieren und Vorlesen nutzen ihn unverändert). Die Breite entscheidet: In schmalen Fenstern werden
/// Vergleiche wischbar, in breiten stehen sie nebeneinander.
/// Entsteht die Oberfläche noch (entwurf, wurzel nil), wächst sie hier Baustein für Baustein; das Endlayout ersetzt sie an
/// derselben Stelle, ohne Umbau. Kam der Text vor dem ersten Baustein oder gestaltet der Gestalter früh (nur Daten), bleibt er offen.
struct DynamischeAntwort: View {
    let wurzel: A2uiLayout.Knoten?
    var entwurf: A2uiEntwurf? = nil
    let text: String
    @State private var textOffen: Bool

    init(wurzel: A2uiLayout.Knoten?, entwurf: A2uiEntwurf? = nil, text: String) {
        self.wurzel = wurzel
        self.entwurf = entwurf
        self.text = text
        _textOffen = State(initialValue: entwurf.map { $0.wurzel == nil || $0.frueh } ?? false)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let wurzel { A2uiBaustein(k: wurzel) } else if let entwurf { EntstehendeFlaeche(entwurf: entwurf) }
            Button { withAnimation(.spring(duration: 0.3)) { textOffen.toggle() } } label: {
                HStack(spacing: 4) {
                    Image(systemName: textOffen ? "chevron.up" : "chevron.down").font(.system(size: 10, weight: .bold))
                    Text(textOffen ? "Volltext ausblenden" : "Volltext anzeigen").font(.jarvis(13))
                }
                .foregroundStyle(Farbe.text2).padding(.vertical, 4).padding(.horizontal, 2).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if textOffen { MarkdownText(text: text, groesse: 15) }
        }
    }
}

/// Die Oberfläche, während der Gestalter sie schreibt: Fortschrittszeile (Bausteine, Sekunden) und darunter, was schon fertig ist.
/// Noch fehlende, schon genannte Bausteine stehen als pulsierende Platzhalter da.
struct EntstehendeFlaeche: View {
    let entwurf: A2uiEntwurf

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !entwurf.fertig {
                TimelineView(.periodic(from: entwurf.beginn, by: 1)) { kontext in
                    let sekunden = Swift.max(0, Int(kontext.date.timeIntervalSince(entwurf.beginn)))
                    let n = entwurf.bausteine
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.mini)
                        Text((n == 0 ? "Jarvis gestaltet die Oberfläche" : "Oberfläche entsteht · \(n) Bausteine") + (sekunden >= 2 ? " · \(sekunden) s" : " …"))
                            .font(.jarvis(13)).foregroundStyle(Farbe.text2)
                    }
                }
            }
            if let w = entwurf.wurzel { A2uiBaustein(k: w) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(.spring(duration: 0.3), value: entwurf.bausteine)
    }
}

/// Ein schon genannter, noch nicht geschriebener Baustein: ruhig pulsierende Fläche, bis er da ist.
private struct PlatzhalterBaustein: View {
    @State private var hell = false
    var body: some View {
        RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Farbe.glas(hell ? 0.12 : 0.04))
            .frame(maxWidth: .infinity).frame(height: 44)
            .onAppear { withAnimation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true)) { hell = true } }
    }
}

/// Bedeutungsfarben aus dem Jarvis-Design.
@MainActor func a2uiTonFarbe(_ ton: A2uiLayout.Ton) -> Color {
    switch ton {
    case .positiv: return Farbe.gruen
    case .negativ: return Farbe.rot
    case .warnung: return Farbe.warnung
    case .info: return Farbe.blau
    case .akzent: return Farbe.haupt
    case .neutral: return Farbe.text2
    }
}

/// Reihenfarben der Diagramme, klar unterscheidbar.
@MainActor private func reihenFarben() -> [Color] { [Farbe.haupt, Farbe.blau, Farbe.gruen, Farbe.violett, Farbe.rot, Farbe.tuerkis, Farbe.gold, Farbe.warnung] }

private let zahlFormat: NumberFormatter = { let f = NumberFormatter(); f.locale = Locale(identifier: "de_DE"); f.numberStyle = .decimal; f.maximumFractionDigits = 2; return f }()
private func zahl(_ d: Double, _ einheit: String) -> String { (zahlFormat.string(from: NSNumber(value: d)) ?? String(d)) + (einheit.isEmpty ? "" : " \(einheit)") }
private func prozent(_ wert: Double, _ max: Double) -> Int { let p = wert / max * 100; return p.isFinite ? Int(p.rounded()) : 0 }

/// Ein Baustein samt Kindern.
struct A2uiBaustein: View {
    let k: A2uiLayout.Knoten

    var body: some View {
        switch k {
        case .spalte(let l): Untereinander(kinder: l)
        case .liste(let l, let w): if w { Nebeneinander(kinder: l) } else { Untereinander(kinder: l) }
        case .zeile(let l): Nebeneinander(kinder: l)
        case .karte(let kind, let ton): KartenRahmen(ton: ton) { A2uiBaustein(k: kind) }
        case .text(let t, let art): TextBaustein(text: t, art: art)
        case .trenner: Rectangle().fill(Farbe.text2.opacity(0.25)).frame(height: 1).padding(.vertical, 2)
        case .bild(let url, let beschreibung, let art): BildBaustein(url: url, beschreibung: beschreibung, art: art)
        case .tabelle(let s, let z): TabellenBaustein(spalten: s, zeilen: z)
        case .diagramm(let art, let titel, let l, let r, let e):
            switch art {
            case .linie: LinienDiagramm(titel: titel, beschriftungen: l, reihen: r, einheit: e)
            case .balken: BalkenDiagramm(titel: titel, beschriftungen: l, reihen: r, einheit: e)
            case .kreis, .ring: KreisDiagramm(titel: titel, beschriftungen: l, werte: r.first?.werte ?? [], einheit: e, ring: art == .ring)
            }
        case .kennzahl(let w, let b, let z, let t, let ton): KennzahlBaustein(wert: w, bezeichnung: b, zusatz: z, trend: t, ton: ton)
        case .fortschritt(let b, let w, let m, let z, let ton, let ring):
            if ring { FortschrittRing(bezeichnung: b, wert: w, max: m, zusatz: z, ton: ton) } else { FortschrittBalken(bezeichnung: b, wert: w, max: m, zusatz: z, ton: ton) }
        case .plakette(let t, let ton):
            let farbe = a2uiTonFarbe(ton)
            Text(t).font(.jarvis(13, .semibold)).lineLimit(1).foregroundStyle(ton == .neutral ? Farbe.text : farbe)
                .padding(.horizontal, 10).padding(.vertical, 4)
                .background(Capsule().fill(farbe.opacity(DesignStand.shared.dunkel ? 0.28 : 0.16)))
        case .merkmale(let e):
            VStack(alignment: .leading, spacing: 5) {
                ForEach(Array(e.enumerated()), id: \.offset) { _, p in
                    HStack(alignment: .top, spacing: 8) {
                        Text(p[0]).font(.jarvis(14)).foregroundStyle(Farbe.text2).frame(maxWidth: .infinity, alignment: .leading).layoutPriority(0.42)
                        Text(p[1]).font(.jarvis(14, .medium)).foregroundStyle(Farbe.text).frame(maxWidth: .infinity, alignment: .leading).layoutPriority(0.58)
                    }
                }
            }
            .textSelection(.enabled)
        case .hinweis(let t, let ton):
            let farbe = a2uiTonFarbe(ton)
            HStack(spacing: 0) {
                Rectangle().fill(farbe).frame(width: 4)
                Text(t).font(.jarvis(15)).foregroundStyle(Farbe.text).padding(.horizontal, 12).padding(.vertical, 10)
                    .frame(maxWidth: .infinity, alignment: .leading).textSelection(.enabled)
            }
            .fixedSize(horizontal: false, vertical: true)
            .background(farbe.opacity(DesignStand.shared.dunkel ? 0.20 : 0.12))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        case .quelle(let titel, let url): QuellenBaustein(titel: titel, url: url)
        case .platzhalter: PlatzhalterBaustein()
        }
    }
}

private struct Untereinander: View {
    let kinder: [A2uiLayout.Knoten]
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(kinder.enumerated()), id: \.offset) { _, k in A2uiBaustein(k: k) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Bausteine nebeneinander, wenn jeder mindestens 150 pt breit sein kann; sonst als wischbare Reihe fester Breite, damit
/// Vergleichskarten lesbar bleiben statt zu schmalen Streifen zu werden.
private struct Nebeneinander: View {
    let kinder: [A2uiLayout.Knoten]
    var body: some View {
        if kinder.count == 1 {
            A2uiBaustein(k: kinder[0])
        } else {
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .top, spacing: 10) {
                    ForEach(Array(kinder.enumerated()), id: \.offset) { _, k in A2uiBaustein(k: k).frame(minWidth: 150, maxWidth: .infinity, alignment: .topLeading) }
                }
                ScrollView(.horizontal) {
                    HStack(alignment: .top, spacing: 10) {
                        ForEach(Array(kinder.enumerated()), id: \.offset) { _, k in A2uiBaustein(k: k).frame(width: 320, alignment: .topLeading) }
                    }
                }
                .scrollIndicators(.automatic)
            }
        }
    }
}

/// Eine Karte: ohne Ton die Glasfläche des Jarvis-Designs, mit Ton farbig hinterlegt (Verlauf und Rand in der Bedeutungsfarbe),
/// damit sie sich deutlich vom klassischen Chattext abhebt.
private struct KartenRahmen<Inhalt: View>: View {
    let ton: A2uiLayout.Ton?
    @ViewBuilder var inhalt: Inhalt
    var body: some View {
        let form = RoundedRectangle(cornerRadius: ton == nil ? 16 : 18, style: .continuous)
        if let ton {
            let farbe = a2uiTonFarbe(ton)
            let staerke = DesignStand.shared.dunkel ? 0.30 : 0.18
            inhalt.padding(14).frame(maxWidth: .infinity, alignment: .topLeading)
                .background(form.fill(LinearGradient(colors: [farbe.opacity(staerke), farbe.opacity(staerke * 0.35)], startPoint: .topLeading, endPoint: .bottomTrailing)))
                .overlay(form.strokeBorder(farbe.opacity(0.45), lineWidth: 1))
        } else {
            inhalt.padding(14).frame(maxWidth: .infinity, alignment: .topLeading)
                .background(form.fill(Farbe.glas(0.05)))
                .overlay(form.strokeBorder(Farbe.glas(0.12), lineWidth: 1))
        }
    }
}

private struct TextBaustein: View {
    let text: String
    let art: A2uiLayout.TextArt
    var body: some View {
        let (groesse, gewicht): (CGFloat, Font.Weight) = {
            switch art {
            case .h1: return (21, .bold)
            case .h2: return (19, .bold)
            case .h3: return (17.5, .semibold)
            case .h4: return (16.5, .semibold)
            case .h5: return (15.5, .semibold)
            case .caption: return (13.5, .regular)
            case .body: return (15, .regular)
            }
        }()
        Text(text).font(.jarvis(groesse, gewicht)).foregroundStyle(art == .caption ? Farbe.text2 : Farbe.text)
            .lineSpacing(groesse * 0.2).fixedSize(horizontal: false, vertical: true).textSelection(.enabled)
    }
}

/// Große Kennzahl: Wert groß in der Tonfarbe, Trendpfeil daneben, Bezeichnung und Vergleich darunter.
private struct KennzahlBaustein: View {
    let wert: String, bezeichnung: String, zusatz: String
    let trend: A2uiLayout.Trend?
    let ton: A2uiLayout.Ton?
    var body: some View {
        let farbe = ton.map(a2uiTonFarbe) ?? Farbe.haupt
        VStack(alignment: .leading, spacing: 2) {
            if !bezeichnung.isEmpty {
                Text(bezeichnung.uppercased()).font(.jarvis(12, .semibold)).kerning(0.6).foregroundStyle(Farbe.text2).lineLimit(1)
            }
            HStack(spacing: 6) {
                Text(wert).font(.jarvis(30, .bold)).foregroundStyle(farbe).lineLimit(1).minimumScaleFactor(0.6)
                if let trend {
                    Image(systemName: trend == .hoch ? "arrow.up.right" : trend == .runter ? "arrow.down.right" : "arrow.right")
                        .font(.system(size: 20, weight: .bold)).foregroundStyle(farbe)
                        .accessibilityLabel(trend == .hoch ? "steigend" : trend == .runter ? "fallend" : "gleichbleibend")
                }
            }
            if !zusatz.isEmpty { Text(zusatz).font(.jarvis(13)).foregroundStyle(Farbe.text2) }
        }
    }
}

private struct FortschrittBalken: View {
    let bezeichnung: String, wert: Double, max: Double, zusatz: String
    let ton: A2uiLayout.Ton?
    var body: some View {
        let farbe = a2uiTonFarbe(ton ?? .info)
        let anteil = Swift.min(1, Swift.max(0, wert / max))
        VStack(alignment: .leading, spacing: 5) {
            HStack {
                Text(bezeichnung).font(.jarvis(14.5, .medium)).foregroundStyle(Farbe.text).lineLimit(1)
                Spacer()
                Text("\(prozent(wert, max)) %").font(.jarvis(14.5, .bold)).foregroundStyle(farbe)
            }
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(farbe.opacity(0.18))
                    if anteil > 0 {
                        Capsule().fill(LinearGradient(colors: [farbe.opacity(0.75), farbe], startPoint: .leading, endPoint: .trailing))
                            .frame(width: g.size.width * anteil)
                    }
                }
            }
            .frame(height: 12)
            if !zusatz.isEmpty { Text(zusatz).font(.jarvis(12.5)).foregroundStyle(Farbe.text2) }
        }
    }
}

/// Ring mit Prozentzahl in der Mitte, Bezeichnung und Vergleich darunter.
private struct FortschrittRing: View {
    let bezeichnung: String, wert: Double, max: Double, zusatz: String
    let ton: A2uiLayout.Ton?
    var body: some View {
        let farbe = a2uiTonFarbe(ton ?? .info)
        let anteil = Swift.min(1, Swift.max(0, wert / max))
        VStack(spacing: 4) {
            ZStack {
                Circle().stroke(farbe.opacity(0.18), lineWidth: 11)
                Circle().trim(from: 0, to: anteil).stroke(farbe, style: StrokeStyle(lineWidth: 11, lineCap: .round)).rotationEffect(.degrees(-90))
                Text("\(prozent(wert, max)) %").font(.jarvis(20, .bold)).foregroundStyle(Farbe.text)
            }
            .frame(width: 98, height: 98).padding(5)
            .accessibilityElement(children: .ignore).accessibilityLabel("\(bezeichnung): \(prozent(wert, max)) Prozent")
            if !bezeichnung.isEmpty { Text(bezeichnung).font(.jarvis(14, .semibold)).foregroundStyle(Farbe.text).lineLimit(1) }
            if !zusatz.isEmpty { Text(zusatz).font(.jarvis(12.5)).foregroundStyle(Farbe.text2).lineLimit(2).multilineTextAlignment(.center) }
        }
        .frame(maxWidth: .infinity)
    }
}

/// Ein Kreissegment (Torte oder Ring) zwischen zwei Winkeln.
private struct Segment: Shape {
    let von: Angle, bis: Angle
    var ring: CGFloat? = nil
    func path(in r: CGRect) -> Path {
        let m = CGPoint(x: r.midX, y: r.midY)
        let radius = Swift.min(r.width, r.height) / 2
        var p = Path()
        if let ring {
            p.addArc(center: m, radius: radius - ring / 2, startAngle: von, endAngle: bis, clockwise: false)
            return p.strokedPath(StrokeStyle(lineWidth: ring))
        }
        p.move(to: m)
        p.addArc(center: m, radius: radius, startAngle: von, endAngle: bis, clockwise: false)
        p.closeSubpath()
        return p
    }
}

/// Kreis- oder Ringdiagramm mit Legende samt Anteilen in Prozent.
private struct KreisDiagramm: View {
    let titel: String, beschriftungen: [String], werte: [Double], einheit: String
    let ring: Bool
    var body: some View {
        let summe = Swift.max(werte.reduce(0, +), .leastNonzeroMagnitude)
        let farben = reihenFarben()
        let winkel = werte.reduce(into: [Double]()) { $0.append(($0.last ?? 0) + $1 / summe * 360) }
        VStack(alignment: .leading, spacing: 8) {
            if !titel.isEmpty { Text(titel).font(.jarvis(15.5, .semibold)).foregroundStyle(Farbe.text) }
            HStack(alignment: .center, spacing: 14) {
                ZStack {
                    ForEach(werte.indices, id: \.self) { i in
                        let start = (i == 0 ? 0 : winkel[i - 1]) - 90
                        let ende = winkel[i] - 90 - (ring && werte.count > 1 ? 1.5 : 0)
                        Segment(von: .degrees(start), bis: .degrees(Swift.max(start, ende)), ring: ring ? 22 : nil).fill(farben[i % farben.count])
                    }
                    if ring { Text(zahl(werte.reduce(0, +), einheit)).font(.jarvis(13.5, .bold)).foregroundStyle(Farbe.text).minimumScaleFactor(0.6).padding(24) }
                }
                .frame(width: 128, height: 128)
                .accessibilityElement(children: .ignore).accessibilityLabel(titel.isEmpty ? "Kreisdiagramm" : titel)
                VStack(alignment: .leading, spacing: 6) {
                    ForEach(beschriftungen.indices, id: \.self) { i in
                        HStack(spacing: 6) {
                            Circle().fill(farben[i % farben.count]).frame(width: 10, height: 10)
                            Text(beschriftungen[i]).font(.jarvis(13.5)).foregroundStyle(Farbe.text).lineLimit(1)
                            Spacer(minLength: 6)
                            Text("\(prozent(i < werte.count ? werte[i] : 0, summe)) %").font(.jarvis(13, .medium)).foregroundStyle(Farbe.text2)
                        }
                    }
                }
                .frame(maxWidth: .infinity)
            }
        }
    }
}

private struct Legende: View {
    let reihen: [A2uiLayout.Reihe]
    var body: some View {
        if reihen.count >= 2 {
            let farben = reihenFarben()
            ScrollView(.horizontal) {
                HStack(spacing: 12) {
                    ForEach(reihen.indices, id: \.self) { i in
                        HStack(spacing: 5) {
                            Circle().fill(farben[i % farben.count]).frame(width: 10, height: 10)
                            Text(reihen[i].name.isEmpty ? "Reihe \(i + 1)" : reihen[i].name).font(.jarvis(12.5)).foregroundStyle(Farbe.text2)
                        }
                    }
                }
            }
            .scrollIndicators(.never)
        }
    }
}

/// Waagerechte Balken: Beschriftung und Wert stehen ausgeschrieben daneben; mit negativen Werten zweiseitig um eine Nulllinie.
private struct BalkenDiagramm: View {
    let titel: String, beschriftungen: [String], reihen: [A2uiLayout.Reihe], einheit: String
    var body: some View {
        let max = Swift.max(reihen.flatMap(\.werte).map(abs).max() ?? 0, .leastNonzeroMagnitude)
        let zweiseitig = reihen.contains { $0.werte.contains { $0 < 0 } }
        let farben = reihenFarben()
        let nulllinie = Farbe.text2.opacity(0.5)
        VStack(alignment: .leading, spacing: 8) {
            if !titel.isEmpty { Text(titel).font(.jarvis(15.5, .semibold)).foregroundStyle(Farbe.text) }
            Legende(reihen: reihen)
            ForEach(beschriftungen.indices, id: \.self) { i in
                VStack(alignment: .leading, spacing: 3) {
                    Text(beschriftungen[i]).font(.jarvis(13)).foregroundStyle(Farbe.text2).lineLimit(2)
                    ForEach(reihen.indices, id: \.self) { r in
                        let w = reihen[r].werte[i]
                        let anteil = Swift.min(1, abs(w) / max)
                        let farbe = farben[r % farben.count]
                        HStack(spacing: 8) {
                            GeometryReader { g in
                                if zweiseitig {
                                    let halb = (g.size.width - 1) / 2
                                    HStack(spacing: 0) {
                                        ZStack(alignment: .trailing) { Color.clear; if w < 0 { Capsule().fill(farbe).frame(width: halb * anteil) } }.frame(width: halb)
                                        Rectangle().fill(nulllinie).frame(width: 1)
                                        ZStack(alignment: .leading) { Color.clear; if w > 0 { Capsule().fill(farbe).frame(width: halb * anteil) } }.frame(width: halb)
                                    }
                                } else if anteil > 0 {
                                    Capsule().fill(farbe).frame(width: g.size.width * anteil)
                                }
                            }
                            .frame(height: 12)
                            Text(zahl(w, einheit)).font(.jarvis(13, .medium)).foregroundStyle(Farbe.text).lineLimit(1).frame(width: 96, alignment: .leading)
                        }
                    }
                }
            }
        }
    }
}

/// Verlauf über die Beschriftungen; kleinster und größter Wert stehen links, erste und letzte Beschriftung darunter.
private struct LinienDiagramm: View {
    let titel: String, beschriftungen: [String], reihen: [A2uiLayout.Reihe], einheit: String
    var body: some View {
        let alle = reihen.flatMap(\.werte)
        let echtMin = alle.min() ?? 0, echtMax = alle.max() ?? 0
        // Gleichbleibende Werte: Bereich nur intern weiten, beschriftet werden nur echte Werte.
        let rand = echtMax == echtMin ? Swift.max(abs(echtMin) * 0.1, 1) : 0
        let min = echtMin - rand, max = echtMax + rand
        // Farben vor dem Canvas lesen (Design-Regel), drinnen nur noch zeichnen.
        let farben = reihenFarben()
        let raster = Farbe.text2.opacity(0.2)
        let n = beschriftungen.count
        VStack(alignment: .leading, spacing: 6) {
            if !titel.isEmpty { Text(titel).font(.jarvis(15.5, .semibold)).foregroundStyle(Farbe.text) }
            Legende(reihen: reihen)
            HStack(alignment: .top, spacing: 6) {
                VStack(alignment: .trailing) {
                    Text(zahl(echtMax, einheit))
                    Spacer()
                    if echtMin != echtMax { Text(zahl(echtMin, einheit)) }
                }
                .font(.jarvis(11.5)).foregroundStyle(Farbe.text2).frame(height: 160)
                Canvas { ctx, groesse in
                    func x(_ i: Int) -> CGFloat { n == 1 ? groesse.width / 2 : groesse.width * CGFloat(i) / CGFloat(n - 1) }
                    func y(_ v: Double) -> CGFloat { groesse.height - CGFloat((v - min) / (max - min)) * groesse.height }
                    for s in 0...3 {
                        let yy = groesse.height * CGFloat(s) / 3
                        var p = Path(); p.move(to: CGPoint(x: 0, y: yy)); p.addLine(to: CGPoint(x: groesse.width, y: yy))
                        ctx.stroke(p, with: .color(raster), lineWidth: 1)
                    }
                    for (r, reihe) in reihen.enumerated() {
                        let farbe = farben[r % farben.count]
                        var p = Path()
                        for (i, v) in reihe.werte.enumerated() { i == 0 ? p.move(to: CGPoint(x: x(i), y: y(v))) : p.addLine(to: CGPoint(x: x(i), y: y(v))) }
                        ctx.stroke(p, with: .color(farbe), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
                        for (i, v) in reihe.werte.enumerated() {
                            ctx.fill(Path(ellipseIn: CGRect(x: x(i) - 3.5, y: y(v) - 3.5, width: 7, height: 7)), with: .color(farbe))
                        }
                    }
                }
                .frame(height: 160).padding(.vertical, 4)
                .accessibilityLabel(titel.isEmpty ? "Liniendiagramm" : titel)
            }
            HStack {
                Text(beschriftungen.first ?? "").lineLimit(1)
                Spacer()
                if n > 1 { Text(beschriftungen.last ?? "").lineLimit(1) }
            }
            .font(.jarvis(12)).foregroundStyle(Farbe.text2)
        }
    }
}

private struct TabellenBaustein: View {
    let spalten: [String]
    let zeilen: [[String]]
    var body: some View {
        // Feste Breite je Spalte nach dem längsten Inhalt, damit Kopf und Zeilen untereinander stehen; breite Tabellen wischen seitlich.
        let breiten = spalten.indices.map { s in CGFloat(Swift.min(230, Swift.max(72, (([spalten[s]] + zeilen.map { $0[s] }).map(\.count).max() ?? 0) * 8 + 24))) }
        ScrollView(.horizontal) {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 0) {
                    ForEach(spalten.indices, id: \.self) { s in
                        Text(spalten[s]).font(.jarvis(14, .semibold)).foregroundStyle(Farbe.text).padding(.horizontal, 10).padding(.vertical, 8).frame(width: breiten[s], alignment: .leading)
                    }
                }
                .background(Farbe.glas(0.08))
                ForEach(zeilen.indices, id: \.self) { z in
                    HStack(alignment: .top, spacing: 0) {
                        ForEach(spalten.indices, id: \.self) { s in
                            Text(zeilen[z][s]).font(.jarvis(14)).foregroundStyle(Farbe.text).padding(.horizontal, 10).padding(.vertical, 7)
                                .frame(width: breiten[s], alignment: .leading).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    .background(z % 2 == 1 ? Farbe.glas(0.03) : Color.clear)
                }
            }
            .textSelection(.enabled)
        }
        .scrollIndicators(.automatic)
        .background(Farbe.glas(0.04))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

private struct BildBaustein: View {
    let url: String, beschreibung: String
    let art: A2uiLayout.BildArt
    @State private var stand: BildLader.Stand = .laedt

    var body: some View {
        let hoehe: CGFloat = {
            switch art {
            case .icon: return 32
            case .avatar: return 48
            case .klein: return 120
            case .mittel: return 180
            case .gross: return 240
            case .kopf: return 200
            }
        }()
        let klein = art == .icon || art == .avatar
        Group {
            switch stand {
            // Kein Bild (Ladefehler, kein Bildtyp): Das Element verschwindet, die Beschreibung steht als kleine Zeile da.
            case .fehler:
                if !beschreibung.isEmpty { Text(beschreibung).font(.jarvis(12.5)).foregroundStyle(Farbe.text3) }
            case .fertig(let bild):
                zuschnitt(Image(nsImage: bild).resizable().scaledToFill(), klein: klein, hoehe: hoehe)
                    .accessibilityLabel(beschreibung.isEmpty ? "Bild" : beschreibung)
            case .laedt:
                zuschnitt(Rectangle().fill(Farbe.glas(0.06)), klein: klein, hoehe: hoehe)
            }
        }
        .task(id: url) {
            stand = BildLader.shared.stand(url)
            if case .laedt = stand { stand = await BildLader.shared.laden(url) }
        }
    }

    @ViewBuilder private func zuschnitt<V: View>(_ v: V, klein: Bool, hoehe: CGFloat) -> some View {
        if art == .avatar {
            v.frame(width: hoehe, height: hoehe).clipShape(Circle())
        } else if klein {
            v.frame(width: hoehe, height: hoehe).clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
        } else {
            v.frame(maxWidth: .infinity).frame(height: hoehe).clipped().clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }
}

private struct QuellenBaustein: View {
    let titel: String, url: String
    var body: some View {
        let host = URL(string: url)?.host.map { $0.hasPrefix("www.") ? String($0.dropFirst(4)) : $0 } ?? ""
        // Öffnet nur auf Franks Klick die Seite im Browser; https ist schon beim Prüfen sichergestellt.
        Button { if let u = URL(string: url) { NSWorkspace.shared.open(u) } } label: {
            HStack(spacing: 6) {
                Image(systemName: "link").font(.system(size: 12, weight: .semibold))
                Text(!host.isEmpty && host != titel ? "\(titel) · \(host)" : titel).font(.jarvis(13.5)).lineLimit(2)
            }
            .foregroundStyle(Farbe.blau).padding(.vertical, 4).contentShape(Rectangle())
        }
        .buttonStyle(.plain).help(url)
    }
}
