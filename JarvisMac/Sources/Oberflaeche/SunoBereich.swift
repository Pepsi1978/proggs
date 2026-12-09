import SwiftUI

/// Suno in den Einstellungen (Konten und APIs), wie SunoBereich.kt am Handy: Frank verbindet hier sein eigenes Suno-Konto über die
/// offizielle Suno-Anmeldung im Browser. Benutzt werden die Suno-Funktionen danach im normalen Chat, nicht hier.
struct SunoBereich: View {
    @State private var anzeige = SunoAnzeige.shared
    @State private var trennenFragen = false

    private static let datum: DateFormatter = {
        let f = DateFormatter(); f.locale = Locale(identifier: "de_DE"); f.dateFormat = "dd.MM.yyyy, HH:mm"; return f
    }()

    var body: some View {
        GlasKarte {
            VStack(alignment: .leading, spacing: 10) {
                KartenTitel(symbol: "music.note", titel: "Suno", farbe: Farbe.kupfer)
                HStack {
                    Text("Suno-Konto").font(.jarvis(13, .semibold)).foregroundStyle(Farbe.text)
                    Spacer()
                    Text(anzeige.anmeldungLaeuft ? "Anmeldung läuft …" : (anzeige.verbunden ? "Verbunden" : "Nicht verbunden"))
                        .font(.jarvis(13)).foregroundStyle(anzeige.verbunden ? Farbe.gruen : Farbe.text3)
                }
                Text("Verbindet dein eigenes Suno-Konto über die offizielle Suno-Schnittstelle (MCP). Danach sagst du Jarvis im normalen Chat, was er mit Suno tun soll: " +
                     "Songs und Playlists finden, Songs analysieren, herunterladen, neue Musik erzeugen, Credits abfragen. Was Credits oder Downloads kostet oder etwas löscht, " +
                     "fragt Jarvis vorher. Die Anmeldung bleibt verschlüsselt nur auf diesem Mac.")
                    .font(.jarvis(12)).foregroundStyle(Farbe.text2)
                if anzeige.verbunden {
                    if let seit = anzeige.seit {
                        Text("Verbunden seit \(Self.datum.string(from: seit)) Uhr.").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                    }
                    Text("Berechtigungen: \(anzeige.scopes.isEmpty ? "–" : anzeige.scopes)").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                    if let liste = anzeige.liste, !liste.werkzeuge.isEmpty {
                        Text("\(liste.werkzeuge.count) Suno-Werkzeuge" + (liste.server.isEmpty ? "" : " · \(liste.server)"))
                            .font(.jarvis(13)).foregroundStyle(Farbe.text)
                        ForEach(Array(liste.werkzeuge.enumerated()), id: \.offset) { _, t in
                            Text("• \(t["name"] as? String ?? "") (\(SunoWerkzeuge.klasse(t).wort))").font(.jarvis(11)).foregroundStyle(Farbe.text3)
                        }
                    } else {
                        Text("Das Werkzeugangebot ist noch nicht gelesen.").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                    }
                }
                if let m = anzeige.meldung { Text(m).font(.jarvis(12)).foregroundStyle(Farbe.text) }
                if anzeige.verbunden && trennenFragen {
                    Text("Suno wirklich trennen? Jarvis widerruft die Anmeldung bei Suno und löscht sie auf diesem Mac.")
                        .font(.jarvis(13)).foregroundStyle(Farbe.rot)
                }
                HStack(spacing: 10) {
                    if !anzeige.verbunden {
                        KapselKnopf(symbol: "link", titel: anzeige.anmeldungLaeuft ? "Anmeldung läuft im Browser …" : "Mit Suno verbinden", hervorgehoben: true) {
                            anzeige.anmeldungStarten()
                        }
                        if anzeige.anmeldungLaeuft {
                            KapselKnopf(symbol: "xmark.circle", titel: "Anmeldung abbrechen") { anzeige.anmeldungAbbrechen() }
                        }
                    } else if trennenFragen {
                        KapselKnopf(symbol: "xmark.circle", titel: "Ja, trennen") { trennenFragen = false; anzeige.trennenStarten() }
                        KapselKnopf(symbol: "arrow.uturn.backward", titel: "Abbrechen") { trennenFragen = false }
                    } else {
                        KapselKnopf(symbol: "arrow.clockwise", titel: "Werkzeuge neu lesen") { anzeige.aktualisierenStarten() }
                        KapselKnopf(symbol: "xmark.circle", titel: "Trennen") { trennenFragen = true }
                    }
                }
            }
        }
        .onAppear { anzeige.auffrischen() }
        .onChange(of: anzeige.verbunden) { trennenFragen = false }
    }
}
