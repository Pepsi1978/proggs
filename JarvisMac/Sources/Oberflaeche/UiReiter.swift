import SwiftUI

/// Reiter „UI“ der Einstellungen (wie am Handy ab 1.8.1041): Auswahl des Antwortdesigns (klassisch oder dynamisch nach Google A2UI)
/// mit Beschreibung und einer echt gerenderten Vorschau (Gesundheits-Dashboard aus Beispieldaten, über denselben Weg wie im Chat).
/// Die Auswahl liest und schreibt direkt `Einstellungen.antwortDesign`; per Sprache gesetzt, zeigt der Reiter sofort den neuen Stand.
struct UiReiter: View {
    @State private var einst = Einstellungen.shared
    /// Die Vorschau folgt der Einstellung, lässt sich aber zum Vergleich umschalten, ohne die Einstellung zu ändern.
    @State private var ansicht: String?
    private static let vorschau: A2uiLayout.Knoten? = A2uiLayout.pruefen(A2uiLayout.beispielGesundheit).wurzel

    var body: some View {
        let dynamisch = einst.dynamischesDesign
        let zeige = ansicht ?? (dynamisch ? "dynamisch" : "klassisch")
        VStack(alignment: .leading, spacing: 18) {
            GlasKarte {
                VStack(alignment: .leading, spacing: 8) {
                    KartenTitel(symbol: "rectangle.3.group.fill", titel: "Antwortdesign")
                    Text("So zeigt Jarvis seine Antworten im Chat. Die Sprachausgabe ist in beiden Designs gleich.").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                    VStack(spacing: 10) {
                        DesignWahl(titel: "Klassisch (Jarvis)", text: "Antworten als gut gegliederter Text mit Stichpunkten, Fettdruck und Symbolen, wie bisher.", gewaehlt: !dynamisch) {
                            einst.antwortDesign = "klassisch"; ansicht = nil
                        }
                        DesignWahl(titel: "Dynamisch (Google A2UI)",
                                   text: "Nach jeder längeren Antwort, getippt oder gesprochen, baut Jarvis eine eigene Oberfläche: farbige Karten, große Kennzahlen, " +
                                       "Fortschrittsringe, Kreis- und Verlaufsdiagramme, Tabellen, Bilder und Vergleiche. Der volle Text bleibt aufklappbar; " +
                                       "kurze Antworten und Fehler bleiben klassisch.", gewaehlt: dynamisch) {
                            einst.antwortDesign = "dynamisch"; ansicht = nil
                        }
                    }
                    .padding(.top, 4)
                    Text("Per Sprache: „Stell das Antwortdesign auf dynamisch“ oder „… auf klassisch“.").font(.jarvis(13)).foregroundStyle(Farbe.text3).padding(.top, 2)
                }
            }
            GlasKarte {
                VStack(alignment: .leading, spacing: 8) {
                    KartenTitel(symbol: "eye.fill", titel: "Vorschau")
                    HStack(spacing: 8) {
                        VorschauKnopf(titel: "Klassisch", aktiv: zeige == "klassisch") { ansicht = "klassisch" }
                        VorschauKnopf(titel: "Dynamisch", aktiv: zeige == "dynamisch") { ansicht = "dynamisch" }
                    }
                    Text("Beispiel: „Wie steht es um meine Gesundheit?“ mit Beispieldaten.").font(.jarvis(13)).foregroundStyle(Farbe.text3).padding(.bottom, 6)
                    if zeige == "dynamisch", let w = Self.vorschau {
                        DynamischeAntwort(wurzel: w, text: A2uiLayout.beispielText)
                    } else {
                        MarkdownText(text: A2uiLayout.beispielText, groesse: 15)
                    }
                }
            }
        }
        // Per Sprache oder Auswahl geändert: Die Vorschau folgt wieder der Einstellung.
        .onChange(of: einst.antwortDesign) { _, _ in ansicht = nil }
    }
}

/// Eine Auswahlkarte: Titel, Beschreibung und Haken; die gewählte ist farbig umrandet.
private struct DesignWahl: View {
    let titel: String, text: String
    let gewaehlt: Bool
    let waehlen: () -> Void
    var body: some View {
        let form = RoundedRectangle(cornerRadius: 16, style: .continuous)
        Button(action: waehlen) {
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: gewaehlt ? "checkmark.circle.fill" : "circle").font(.system(size: 20)).foregroundStyle(gewaehlt ? Farbe.haupt : Farbe.text2)
                VStack(alignment: .leading, spacing: 4) {
                    Text(titel).font(.jarvis(16.5, .semibold)).foregroundStyle(Farbe.text)
                    Text(text).font(.jarvis(14)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true).multilineTextAlignment(.leading)
                }
                Spacer(minLength: 0)
            }
            .padding(14).frame(maxWidth: .infinity, alignment: .leading)
            .background(form.fill(gewaehlt ? Farbe.haupt.opacity(0.12) : Farbe.glas(0.04)))
            .overlay(form.strokeBorder(gewaehlt ? Farbe.haupt : Farbe.glas(0.14), lineWidth: gewaehlt ? 2 : 1))
            .contentShape(form)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(gewaehlt ? [.isSelected] : [])
    }
}

/// Umschalter der Vorschau (ändert nur die Ansicht, nicht die Einstellung).
private struct VorschauKnopf: View {
    let titel: String
    let aktiv: Bool
    let aktion: () -> Void
    var body: some View {
        Button(action: aktion) {
            Text(titel).font(.jarvis(13, .semibold)).foregroundStyle(aktiv ? Farbe.haupt : Farbe.text2)
                .padding(.horizontal, 14).padding(.vertical, 6)
                .background(Capsule().fill(aktiv ? Farbe.haupt.opacity(0.15) : Farbe.glas(0.05)))
                .overlay(Capsule().strokeBorder(aktiv ? Farbe.haupt.opacity(0.6) : Farbe.glas(0.12), lineWidth: 1))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}
