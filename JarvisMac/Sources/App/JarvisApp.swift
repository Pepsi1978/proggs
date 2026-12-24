import AppKit
import SwiftUI
import UserNotifications

@main
struct JarvisApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) var delegate

    var body: some Scene {
        Window("Jarvis", id: "haupt") {
            HauptFenster()
                .frame(minWidth: 980, minHeight: 640)
        }
        .windowStyle(.hiddenTitleBar)
        .defaultSize(width: 1280, height: 820)

        MenuBarExtra("Jarvis", systemImage: "waveform.circle.fill") {
            MenueLeiste()
        }
        .menuBarExtraStyle(.window)
    }
}

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    /// Vor dem Ende des Starts (wie Apple verlangt): Ein Klick auf eine Fehlermitteilung, der Jarvis erst startet, kommt so noch an (Reparaturauftrag).
    func applicationWillFinishLaunching(_ notification: Notification) {
        UNUserNotificationCenter.current().delegate = MitteilungsEmpfaenger.shared
    }
    func applicationDidFinishLaunching(_ notification: Notification) {
        Logbuch.shared.schreib("system", "Jarvis \(AppInfo.version) gestartet")
        // Netzlage zuerst: Verbindungsstörungen werden ab jetzt vor einer Fehlermeldung eingeordnet (wie am Handy ab 1.8.1021).
        Netzlage.shared.starte()
        // Alle Schlüssel gleich beim Start in den Tresor übernehmen und für das Schwärzen bekannt machen, nicht erst bei der ersten Nutzung.
        try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: Pfade.unterstuetzung.path)
        try? FileManager.default.setAttributes([.posixPermissions: 0o700], ofItemAtPath: Pfade.gespraeche.path)
        _ = Einstellungen.shared
        _ = VorleseEinstellungen.shared
        Task { _ = await CodexAnmeldung.shared.angemeldet }
        Task.detached(priority: .utility) { AblageLader.aufraeumen() }
        AblageAbgleich.shared.hochfahren()
        ListenSpeicher.shared.hochfahren()
        GedaechtnisBestand.shared.hochfahren()
        ErinnerungPlaner.shared.starten()
        Task { _ = await McpKlient.shared.werkzeuge(frisch: true) }
        AppSteuerung.shared.hochfahren()
        LeiserStart.anwenden()
        LeiserStart.beobachten()
    }
    func applicationWillTerminate(_ notification: Notification) {
        TresorSperre.shared.sperren()
        Einstellungen.shared.zugangSichern()
        VorleseEinstellungen.shared.zugangSichern()
        Logbuch.shared.schreib("system", "Jarvis beendet")
        Logbuch.schreiber.sync {}
        GespraechsSpeicher.abschliessen()
    }
    /// Klick im Dock, während nur eine Fernwartung offen ist: Jarvis' eigenes Fenster soll trotzdem erscheinen.
    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows: Bool) -> Bool {
        guard hasVisibleWindows, !AppSteuerung.shared.hauptfensterDa else { return true }
        AppSteuerung.shared.fensterZeigen()
        return false
    }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }
}

/// Nach einer automatischen Installation drängt sich Jarvis nicht vor die laufende Arbeit (wie JarvisWindows ab 1.0.67/1.0.68): Die Verteilung
/// beendet die App mit SIGTERM und öffnet die neue Fassung mit `open`, das sie nach vorn holt. War Jarvis vorher nicht vorn, blendet es sich
/// gleich wieder aus; ein Klick im Dock oder ⌥⌘K zeigt es.
enum LeiserStart {
    private static var marke: URL { Pfade.unterstuetzung.appendingPathComponent("leise-starten") }
    nonisolated(unsafe) private static var quelle: DispatchSourceSignal?

    @MainActor static func beobachten() {
        // Leerer Empfänger statt SIG_IGN: Ignorieren erbten auch die Befehle, die Jarvis startet, und ließen sich dann nicht mehr beenden.
        signal(SIGTERM) { _ in }
        let q = DispatchSource.makeSignalSource(signal: SIGTERM, queue: .global(qos: .userInitiated))
        q.setEventHandler {
            // Die Installation tauscht die App nach einer Sekunde: Hängt der Hauptfaden, endet Jarvis trotzdem rechtzeitig.
            DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + 0.8) { _exit(0) }
            DispatchQueue.main.async {
                MainActor.assumeIsolated {
                    let vorn = NSApp.isActive && NSApp.windows.contains { $0.canBecomeMain && $0.isVisible && !$0.isMiniaturized }
                    if vorn { try? FileManager.default.removeItem(at: marke) } else { try? Data().write(to: marke) }
                    NSApp.terminate(nil)
                }
            }
        }
        q.resume()
        quelle = q
    }

    /// Gilt einmal und nur kurz: Nach einer abgebrochenen Installation soll ein späterer Start von Hand das Fenster zeigen.
    @MainActor static func anwenden() {
        guard let zeit = (try? FileManager.default.attributesOfItem(atPath: marke.path))?[.modificationDate] as? Date else { return }
        try? FileManager.default.removeItem(at: marke)
        guard Date().timeIntervalSince(zeit) < 120 else { return }
        Task {
            // `open` aktiviert die App erst nach dem Start: Vorher ausgeblendet, käme sie gleich wieder hervor.
            for _ in 0..<30 {
                if NSApp.isActive { NSApp.hide(nil); break }
                try? await Task.sleep(for: .milliseconds(100))
            }
            log("system", "Nach der Installation im Hintergrund gestartet", wo: "App")
        }
    }
}
