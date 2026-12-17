import AppKit

/// Duenne Huelle, damit Ansichtsmodelle eine Ja/Nein-Frage stellen koennen, ohne ein Fenster zu
/// kennen. 1:1-Port von Services/Dialoge.cs -- MessageBox wird zu NSAlert.
@MainActor
enum Dialoge {
    /// Titel des gerade offenen Fensters: die Fernsteuerung meldet es als "wartet auf Freigabe am Mac".
    /// Bei verschachtelten Fenstern zählt das innerste; schließt es, gilt wieder das äußere.
    private static var offeneTitel: [String] = []
    static var offenerTitel: String? { offeneTitel.last }

    /// Wie die Ja/Nein-Fenster der Update-Skripte: Ohne Antwort gilt nach vier Minuten "Nein". Vorher hielt ein
    /// unbeantwortetes Fenster (Start aus Jarvis, niemand am Mac) den ganzen Sammellauf und die app-weite Sperre fest.
    static let frageFrist: TimeInterval = 240
    private static let hinweisFrist: TimeInterval = 600

    static func zeigen(_ fenster: NSAlert, hoechstens: TimeInterval) -> NSApplication.ModalResponse {
        offeneTitel.append(fenster.messageText)
        Fernsteuerung.shared.sofortMelden()
        defer { offeneTitel.removeLast(); Fernsteuerung.shared.sofortMelden() }
        let ende = Date().addingTimeInterval(hoechstens)
        // Jede Sekunde statt einmal: Liegt beim Ablauf ein inneres Fenster darueber, schliesst dieses hier danach.
        let takt = Timer(timeInterval: 1, repeats: true) { _ in
            MainActor.assumeIsolated {
                guard Date() >= ende, NSApp.modalWindow === fenster.window else { return }
                NSApp.stopModal(withCode: .abort)
                // stopModal wirkt erst mit dem naechsten Ereignis; abortModal wuerfe eine Ausnahme durch Swift-Code.
                if let wecken = NSEvent.otherEvent(with: .applicationDefined, location: .zero, modifierFlags: [], timestamp: 0,
                                                   windowNumber: 0, context: nil, subtype: 0, data1: 0, data2: 0) {
                    NSApp.postEvent(wecken, atStart: false)
                }
            }
        }
        RunLoop.main.add(takt, forMode: .common)
        defer { takt.invalidate() }
        let antwort = fenster.runModal()
        if antwort == .abort {
            Diagnose.ereignis(.warnung, "dialog", "dialog.ohne-antwort", "Keine Antwort in \(Int(hoechstens)) s: \(fenster.messageText)")
        }
        return antwort
    }

    /// Fragt nach und gibt true bei "Ja" zurueck. "Nein" ist wie unter Windows die Vorgabe:
    /// eine versehentlich bestaetigte Frage darf nie ein Update ausloesen.
    static func fragen(_ text: String, _ titel: String) -> Bool {
        let hinweis = NSAlert()
        hinweis.messageText = titel
        hinweis.informativeText = text + "\n\nOhne Antwort gilt nach \(Int(frageFrist / 60)) Minuten „Nein“."
        hinweis.alertStyle = .informational
        // Die erste Taste ist die vorgewaehlte; deshalb steht "Nein" vorn.
        hinweis.addButton(withTitle: "Nein")
        hinweis.addButton(withTitle: "Ja")
        return zeigen(hinweis, hoechstens: frageFrist) == .alertSecondButtonReturn
    }

    static func hinweis(_ text: String, _ titel: String = "Updater-Zentrale macOS") {
        let fenster = NSAlert()
        fenster.messageText = titel
        fenster.informativeText = text
        fenster.alertStyle = .informational
        fenster.addButton(withTitle: "OK")
        _ = zeigen(fenster, hoechstens: hinweisFrist)
    }
}
