import Foundation

/// Ergebnis eines Kommandozeilen-Aufrufs. 1:1 zu `BefehlErgebnis` aus Kommandozeile.cs.
struct BefehlErgebnis: Sendable {
    let exitCode: Int
    let ausgabe: String
    let abgelaufen: Bool
    /// Nur stdout, ohne die Warnungen auf stderr -- fuer maschinenlesbare Antworten (`brew info --json`).
    var standardAusgabe: String = ""
}

/// Der Abbrechen-Knopf einer Karte. Liegt als Task-Local um den ganzen Update-Lauf, damit jeder Aufruf von
/// `Kommandozeile.ausfuehren` in diesem Lauf ihn sieht, ohne dass ihn jeder Anbieter durchreichen muss.
final class AbbruchMarke: @unchecked Sendable {
    @TaskLocal static var aktuell: AbbruchMarke?

    private let schloss = NSLock()
    private var gesetzt = false

    var istAbgebrochen: Bool {
        schloss.lock()
        defer { schloss.unlock() }
        return gesetzt
    }

    func abbrechen() {
        schloss.lock()
        defer { schloss.unlock() }
        gesetzt = true
    }
}

/// Fuehrt Konsolenwerkzeuge aus und gibt deren gesamte Ausgabe zurueck.
///
/// brew, npm und die Update-Skripte malen ihren Fortschritt mit Steuerzeichen -- die werden
/// entfernt, damit das Protokoll lesbar bleibt (genau wie bei winget unter Windows).
enum Kommandozeile {

    /// Steuerzeichen und ANSI-Sequenzen. Identisches Muster wie in der Windows-Fassung.
    private static let steuerzeichen = try! NSRegularExpression(
        pattern: "\\x1B\\[[0-9;?]*[ -/]*[@-~]|[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]")

    /// Umgebung fuer jeden Aufruf.
    ///
    /// Eine aus dem Finder gestartete .app erbt einen minimalen PATH. Homebrew, npm und die
    /// eigenen Werkzeuge liegen darin NICHT -- deshalb wird der PATH hier ergaenzt, statt sich
    /// auf den geerbten zu verlassen. `HOMEBREW_NO_AUTO_UPDATE` haelt jede Pruefung kurz: ohne das
    /// laedt brew bei jedem zweiten Aufruf seinen Katalog neu und jede Karte braucht 30 Sekunden.
    static var umgebung: [String: String] {
        var umwelt = ProcessInfo.processInfo.environment
        let zusatz = [
            "/opt/homebrew/bin", "/opt/homebrew/sbin", "/usr/local/bin",
            (Pfade.heim as NSString).appendingPathComponent(".local/bin"),
            (Pfade.heim as NSString).appendingPathComponent(".lmstudio/bin"),
            "/usr/bin", "/bin", "/usr/sbin", "/sbin"
        ]
        let vorhanden = (umwelt["PATH"] ?? "").split(separator: ":").map(String.init)
        var pfade = vorhanden
        for eintrag in zusatz where !pfade.contains(eintrag) { pfade.append(eintrag) }
        umwelt["PATH"] = pfade.joined(separator: ":")
        umwelt["HOMEBREW_NO_AUTO_UPDATE"] = "1"
        umwelt["HOMEBREW_NO_ENV_HINTS"] = "1"

        // Die eigenen Update-Skripte (update-launcher.sh, rebuild-overlay.sh) bauen mit swiftc.
        // Zeigt `xcode-select -p` auf Xcode.app und ist dessen Lizenz nicht angenommen, bricht
        // JEDER dieser Builds mit "You have not agreed to the Xcode license agreements" ab -- und
        // der Launcher bliebe nach dem Beenden ungebaut zurueck. Die Command Line Tools bauen ohne
        // Lizenzabfrage; sie sind hier deshalb fest gesetzt.
        // Dauerhaft loesbar nur vom Benutzer selbst: `sudo xcodebuild -license accept`.
        if FileManager.default.fileExists(atPath: "/Library/Developer/CommandLineTools/usr/bin/swiftc") {
            umwelt["DEVELOPER_DIR"] = "/Library/Developer/CommandLineTools"
        }

        // Ohne Terminal keine Fortschrittsbalken -- die machen das Protokoll unlesbar.
        umwelt["TERM"] = "dumb"
        umwelt["NO_COLOR"] = "1"

        // Manche Casks (dotnet-sdk) raeumen alte Pakete per sudo weg. Ohne Terminal kann sudo kein
        // Passwort lesen ("a terminal is required to read the password"); mit SUDO_ASKPASS fragt es
        // ueber einen Helfer, und Homebrew reicht die Variable durch und haengt selbst `-A` an.
        // Der Helfer zeigt einen macOS-Passwortdialog (osascript) und gibt die Eingabe zurueck.
        if let askpass = askpassHelfer { umwelt["SUDO_ASKPASS"] = askpass }

        // Gegenstueck zu `FrischeUmgebung` (Windows 1.3.22): ein JDK-Update kann den Ordner hinter
        // JAVA_HOME wegraeumen -- sdkmanager bricht dann mit "JAVA_HOME is set to an invalid
        // directory" ab, bis die App neu gestartet wird. Ein ungueltiger Wert wird deshalb durch das
        // Homebrew-JDK ersetzt (stabiler opt-Pfad) oder entfernt; ein gueltiger bleibt unangetastet.
        // FEHLT JAVA_HOME ganz (App aus dem Finder gestartet, erbt die Shell-Variable nicht), gilt
        // dasselbe: das Homebrew-JDK ist nicht systemweit registriert, `/usr/libexec/java_home`
        // findet nichts, und sdkmanager endet mit Code 1 ("Unable to locate a Java Runtime").
        let javaHome = umwelt["JAVA_HOME"] ?? ""
        if javaHome.istLeer
            || !FileManager.default.fileExists(atPath: (javaHome as NSString).appendingPathComponent("bin/java")) {
            let ersatz = "/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home"
            if FileManager.default.fileExists(atPath: (ersatz as NSString).appendingPathComponent("bin/java")) {
                umwelt["JAVA_HOME"] = ersatz
            } else {
                umwelt.removeValue(forKey: "JAVA_HOME")
            }
        }
        return umwelt
    }

    /// Pfad des Askpass-Helfers; wird einmal je Lauf der App angelegt (chmod 755), danach nur
    /// zurueckgegeben. nil, wenn er sich nicht schreiben laesst -- dann bleibt es beim alten
    /// Verhalten, und `BrewAktualisierer.fehlergrundText` erklaert den Terminal-Weg.
    private static let askpassHelfer: String? = {
        let pfad = (Pfade.benutzerOrdner as NSString).appendingPathComponent("askpass.sh")
        let inhalt = """
        #!/bin/sh
        # Askpass-Helfer der Updater-Zentrale macOS. sudo (aus Homebrew heraus) hat kein Terminal und
        # ruft dieses Skript auf; es zeigt einen Passwortdialog und schreibt die Eingabe auf stdout.
        # Abbrechen oder 5 Minuten ohne Antwort beenden das Skript mit Fehler -- sudo gibt dann auf.
        /usr/bin/osascript <<'ENDE'
        set antwort to display dialog "Homebrew braucht für dieses Update das Mac-Passwort (sudo)." & return & return & "Updater-Zentrale macOS" default answer "" with hidden answer with title "Updater-Zentrale macOS" with icon caution buttons {"Abbrechen", "OK"} default button "OK" cancel button "Abbrechen" giving up after 300
        if gave up of antwort then error "gave up" number -128
        text returned of antwort
        ENDE

        """
        Pfade.ordnerAnlegen(Pfade.benutzerOrdner)
        let vorhanden = (try? String(contentsOfFile: pfad, encoding: .utf8)) ?? ""
        if vorhanden != inhalt {
            guard (try? inhalt.write(toFile: pfad, atomically: true, encoding: .utf8)) != nil else { return nil }
        }
        guard (try? FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: pfad)) != nil else { return nil }
        return pfad
    }()

    /// Fuehrt ein Programm aus und wartet auf das Ergebnis.
    /// - Parameter argumente: als EINE Zeile wie unter Windows; wird nach Shell-Regeln zerlegt.
    static func ausfuehren(_ datei: String,
                           _ argumente: String,
                           zeitlimit: TimeInterval,
                           arbeitsverzeichnis: String? = nil) async -> BefehlErgebnis {
        await ausfuehren(datei, zerlegen(argumente), zeitlimit: zeitlimit,
                         arbeitsverzeichnis: arbeitsverzeichnis)
    }

    /// Fuehrt ein Programm mit bereits zerlegten Argumenten aus -- der sichere Weg, wenn ein
    /// Argument Leerzeichen enthaelt (Pfade wie "/Applications/Visual Studio Code.app").
    ///
    /// Mit `lebenszeichen` ist `zeitlimit` eine Ruhezeit: abgebrochen wird erst, wenn so lange weder
    /// Ausgabe kam noch sich der Wert von `lebenszeichen` geaendert hat (etwa die Groesse eines
    /// Download-Ordners) -- ein langsamer, aber laufender Download wird so nie abgewuergt, ein
    /// haengender schon. Hoechstens `hoechstdauer` insgesamt.
    static func ausfuehren(_ datei: String,
                           _ argumente: [String],
                           zeitlimit: TimeInterval,
                           arbeitsverzeichnis: String? = nil,
                           lebenszeichen: (@Sendable () -> Int64)? = nil,
                           hoechstdauer: TimeInterval = 8 * 3600,
                           zusatzUmgebung: [String: String] = [:]) async -> BefehlErgebnis {
        let umwelt = umgebung.merging(zusatzUmgebung) { _, neu in neu }
        // Hier gelesen: Task-Locals kommen auf dem Dispatch-Thread unten nicht an.
        let abbruch = AbbruchMarke.aktuell
        return await withCheckedContinuation { fortsetzung in
            // Eigener Thread: Process blockiert, und der MainActor darf dabei nie stehenbleiben.
            DispatchQueue.global(qos: .userInitiated).async {
                let ergebnis = ausfuehrenBlockierend(datei, argumente, zeitlimit: zeitlimit,
                                                     arbeitsverzeichnis: arbeitsverzeichnis,
                                                     umwelt: umwelt, lebenszeichen: lebenszeichen,
                                                     hoechstdauer: hoechstdauer, abbruch: abbruch)
                fortsetzung.resume(returning: ergebnis)
            }
        }
    }

    private static func ausfuehrenBlockierend(_ datei: String,
                                              _ argumente: [String],
                                              zeitlimit: TimeInterval,
                                              arbeitsverzeichnis: String?,
                                              umwelt: [String: String],
                                              lebenszeichen: (@Sendable () -> Int64)? = nil,
                                              hoechstdauer: TimeInterval = 8 * 3600,
                                              abbruch: AbbruchMarke? = nil) -> BefehlErgebnis {
        let wurdeAbgebrochen = { abbruch?.istAbgebrochen == true }
        // Schon abgebrochen: kein weiterer Schritt desselben Updates startet mehr.
        if wurdeAbgebrochen() {
            return BefehlErgebnis(exitCode: -1, ausgabe: "Abgebrochen.", abgelaufen: true)
        }
        guard FileManager.default.isExecutableFile(atPath: datei) else {
            return BefehlErgebnis(exitCode: -1,
                                  ausgabe: "Start fehlgeschlagen: \((datei as NSString).lastPathComponent) wurde nicht gefunden (\(datei)).",
                                  abgelaufen: false)
        }

        let prozess = Process()
        prozess.executableURL = URL(fileURLWithPath: datei)
        prozess.arguments = argumente
        prozess.environment = umwelt
        if let arbeitsverzeichnis, !arbeitsverzeichnis.isEmpty {
            prozess.currentDirectoryURL = URL(fileURLWithPath: arbeitsverzeichnis)
        }

        let ausgabeRohr = Pipe()
        let fehlerRohr = Pipe()
        prozess.standardOutput = ausgabeRohr
        prozess.standardError = fehlerRohr
        // Kein Terminal an stdin: sonst wartet ein Werkzeug, das nachfragen will, endlos.
        prozess.standardInput = FileHandle.nullDevice

        // Waehrend des Laufs mitlesen: ein volles Pipe-Puffer-Fenster (64 KB) wuerde den
        // Kindprozess sonst blockieren und den Aufruf haengen lassen.
        var ausgabeDaten = Data()
        var fehlerDaten = Data()
        var ausgabeZu = false
        var fehlerZu = false
        let schleuse = DispatchQueue(label: "updaterzentrale.kommandozeile.io")
        ausgabeRohr.fileHandleForReading.readabilityHandler = { griff in
            let stueck = griff.availableData
            schleuse.sync { if stueck.isEmpty { ausgabeZu = true } else { ausgabeDaten.append(stueck) } }
        }
        fehlerRohr.fileHandleForReading.readabilityHandler = { griff in
            let stueck = griff.availableData
            schleuse.sync { if stueck.isEmpty { fehlerZu = true } else { fehlerDaten.append(stueck) } }
        }

        do {
            try prozess.run()
        } catch {
            ausgabeRohr.fileHandleForReading.readabilityHandler = nil
            fehlerRohr.fileHandleForReading.readabilityHandler = nil
            return BefehlErgebnis(exitCode: -1,
                                  ausgabe: "Start fehlgeschlagen: \(error.localizedDescription)",
                                  abgelaufen: false)
        }

        var abgelaufen = false
        if zeitlimit > 0 {
            var ende = Date().addingTimeInterval(zeitlimit)
            if let lebenszeichen {
                let deckel = Date().addingTimeInterval(max(zeitlimit, hoechstdauer))
                var letztesZeichen = lebenszeichen()
                var letzteMenge = 0
                var naechstePruefung = Date().addingTimeInterval(5)
                while prozess.isRunning && Date() < ende && Date() < deckel && !wurdeAbgebrochen() {
                    Thread.sleep(forTimeInterval: 0.05)
                    guard Date() >= naechstePruefung else { continue }
                    naechstePruefung = Date().addingTimeInterval(5)
                    let zeichen = lebenszeichen()
                    let menge = schleuse.sync { ausgabeDaten.count + fehlerDaten.count }
                    if zeichen != letztesZeichen || menge != letzteMenge {
                        letztesZeichen = zeichen
                        letzteMenge = menge
                        ende = Date().addingTimeInterval(zeitlimit)
                    }
                }
            } else {
                while prozess.isRunning && Date() < ende && !wurdeAbgebrochen() {
                    Thread.sleep(forTimeInterval: 0.05)
                }
            }
        } else if abbruch != nil {
            while prozess.isRunning && !wurdeAbgebrochen() {
                Thread.sleep(forTimeInterval: 0.05)
            }
        }
        if prozess.isRunning && (zeitlimit > 0 || wurdeAbgebrochen()) {
            // Erst freundlich, dann hart -- ein haengender Installer soll die App nicht binden.
            // Der ganze Prozessbaum geht mit: ein Installer-Kind, das weiterlaeuft, hielte
            // sonst das Programm (und die Ausgabe-Pipe) fest.
            let nachfahren = prozessbaum(prozess.processIdentifier)
            prozess.terminate()
            for pid in nachfahren { kill(pid, SIGTERM) }
            let gnadenfrist = Date().addingTimeInterval(5)
            while prozess.isRunning && Date() < gnadenfrist { Thread.sleep(forTimeInterval: 0.05) }
            if prozess.isRunning { kill(prozess.processIdentifier, SIGKILL) }
            for pid in nachfahren where kill(pid, 0) == 0 { kill(pid, SIGKILL) }
            abgelaufen = true
        }
        prozess.waitUntilExit()

        // Nicht auf das Ende der Pipe warten: ein vom Skript gestartetes Programm (etwa der neu
        // gebaute Launcher) erbt sie und haelt sie offen, solange es laeuft -- der Lauf hinge dann,
        // obwohl das Skript laengst fertig ist. Nach dem Prozessende gibt es eine kurze Frist zum
        // Nachlesen, danach zaehlt, was da ist.
        let nachlesen = Date().addingTimeInterval(2)
        while Date() < nachlesen && !schleuse.sync(execute: { ausgabeZu && fehlerZu }) {
            Thread.sleep(forTimeInterval: 0.05)
        }
        ausgabeRohr.fileHandleForReading.readabilityHandler = nil
        fehlerRohr.fileHandleForReading.readabilityHandler = nil

        // Tolerant dekodiert: Ein einziges ungueltiges Byte (abgeschnittenes Zeichen, fremde Kodierung) liess sonst die
        // GANZE Ausgabe leer erscheinen, und eine leere Liste offener Pakete liest sich als "aktuell".
        let ausgabe = schleuse.sync { String(decoding: ausgabeDaten, as: UTF8.self) }
        let fehler = schleuse.sync { String(decoding: fehlerDaten, as: UTF8.self) }

        var text = ausgabe
        if !fehler.istLeer { text += "\n" + fehler }

        return BefehlErgebnis(exitCode: Int(prozess.terminationStatus),
                              ausgabe: saeubern(text),
                              abgelaufen: abgelaufen,
                              standardAusgabe: saeubern(ausgabe))
    }

    /// Alle Nachfahren eines Prozesses (Kinder, Enkel …), ermittelt ueber `pgrep -P`.
    static func prozessbaum(_ wurzel: pid_t) -> [pid_t] {
        var gefunden: [pid_t] = []
        var offen = [wurzel]
        while let pid = offen.popLast(), gefunden.count < 500 {
            let suche = Process()
            suche.executableURL = URL(fileURLWithPath: "/usr/bin/pgrep")
            suche.arguments = ["-P", String(pid)]
            let rohr = Pipe()
            suche.standardOutput = rohr
            suche.standardError = FileHandle.nullDevice
            guard (try? suche.run()) != nil else { continue }
            let daten = rohr.fileHandleForReading.readDataToEndOfFile()
            suche.waitUntilExit()
            let kinder = String(decoding: daten, as: UTF8.self)
                .split(separator: "\n").compactMap { pid_t($0.trimmingCharacters(in: .whitespaces)) }
            for kind in kinder where !gefunden.contains(kind) {
                gefunden.append(kind)
                offen.append(kind)
            }
        }
        return gefunden
    }

    /// Startet ein Programm und wartet NICHT.
    @discardableResult
    static func starten(_ datei: String, _ argumente: [String] = [],
                        arbeitsverzeichnis: String? = nil) -> Bool {
        guard FileManager.default.isExecutableFile(atPath: datei) else { return false }
        let prozess = Process()
        prozess.executableURL = URL(fileURLWithPath: datei)
        prozess.arguments = argumente
        prozess.environment = umgebung
        if let arbeitsverzeichnis, !arbeitsverzeichnis.isEmpty {
            prozess.currentDirectoryURL = URL(fileURLWithPath: arbeitsverzeichnis)
        }
        do { try prozess.run(); return true } catch { return false }
    }

    /// Zerlegt eine Argumentzeile nach Shell-Regeln (Anfuehrungszeichen halten zusammen).
    /// Unter Windows uebernimmt das der Prozessstarter; auf macOS braucht Process ein Feld.
    static func zerlegen(_ zeile: String) -> [String] {
        var teile: [String] = []
        var aktuell = ""
        var inAnfuehrung: Character? = nil
        var hatInhalt = false

        for zeichen in zeile {
            if let anfuehrung = inAnfuehrung {
                if zeichen == anfuehrung { inAnfuehrung = nil } else { aktuell.append(zeichen) }
            } else if zeichen == "\"" || zeichen == "'" {
                inAnfuehrung = zeichen
                hatInhalt = true
            } else if zeichen == " " || zeichen == "\t" {
                if !aktuell.isEmpty || hatInhalt { teile.append(aktuell); aktuell = ""; hatInhalt = false }
            } else {
                aktuell.append(zeichen)
            }
        }
        if !aktuell.isEmpty || hatInhalt { teile.append(aktuell) }
        return teile
    }

    /// Maskiert einen Wert fuer einfache Anfuehrungszeichen in sh/zsh.
    static func einfachZitiert(_ wert: String) -> String {
        "'" + wert.replacingOccurrences(of: "'", with: "'\\''") + "'"
    }

    /// Entfernt Steuerzeichen und vereinheitlicht die Zeilenenden.
    ///
    /// Werkzeuge malen ihre Fortschrittszeile mit nackten Wagenruecklaeufen neu. Die muessen zu
    /// Zeilenumbruechen werden, sonst klebt die naechste Zeile hinter Fortschrittsresten und
    /// kein Parser findet sie wieder.
    private static func saeubern(_ text: String) -> String {
        let bereich = NSRange(text.startIndex..., in: text)
        let ohneSteuerung = steuerzeichen.stringByReplacingMatches(in: text, options: [],
                                                                   range: bereich, withTemplate: "")
        return ohneSteuerung
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .trimmed
    }
}
