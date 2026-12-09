// Jarvis-Dialogwächter (Mac): erkennt Fenster und Dialoge, die auf Franks Bestätigung oder Eingabe warten, und meldet
// den vollständigen Stand an den Jarvis-Relay (POST /pc/dialoge). Jarvis auf Handy und Tablet sagt das an und bietet die
// Fernwartung zu genau diesem Rechner an. Der Wächter bestätigt nie etwas, klickt nichts, liest keine Feldinhalte und
// öffnet keinen Port: Er ist nur ausgehend und gehört nicht zum Fernwartungszugang (main.swift bleibt unberührt).
//
// Rechte: Wie die Fernsteuerung startet er aus Terminal.app (starten.command) und erbt so „Bedienungshilfen“; damit liest
// er per Accessibility die Fenster aller Programme (Untertyp AXDialog/AXSystemDialog, modale Fenster, Sheets). Ohne das
// Recht erkennt er nur die geschützten Systemdialoge über die Fensterliste und meldet ax=false.
//
// Erkennung je Durchgang (alle 2 s):
//  - geschützte Systemprozesse (SecurityAgent, coreautha, UserNotificationCenter, CoreServicesUIAgent …) mit sichtbarem Fenster:
//    ohne jeden Text, als „nur direkt am Mac sicher bestätigbar“ gekennzeichnet;
//  - jedes Programm mit Fenstern: Dialoge und Sheets mit mindestens einer echten Schaltfläche, ohne Datei-Browser (Sichern/Öffnen).
//  Gemeldet wird ein Dialog erst, wenn er seit VERWEIL_S ununterbrochen offen ist (keine Fehlalarme bei kurzen Rückfragen).
//  Text: Titel und höchstens 160 Zeichen Hinweistext, nie bei Passwortfeld oder vertraulich klingendem Inhalt.
// Gesendet wird bei jeder Änderung und als Lebenszeichen alle PULS_S; bleibt es aus, gilt der Stand beim Relay als unbekannt.
// Protokoll: ~/Library/Logs/JarvisFernsteuerung/dialogwaechter.log (über starten.command).

import AppKit
import ApplicationServices
import CoreGraphics
import Foundation

let ABSTAND_S: Double = 2
let VERWEIL_S: Double = 10  // Terminal- und Programmrückfragen, die sich selbst erledigen, stehen 4–8 s (gemessen 09.12.2026)
let PULS_S: Double = 30
let HINWEIS_MAX = 160
/// So viele Durchgänge darf ein gemeldeter Dialog fehlen, bevor er als geschlossen gilt: Ein Programm, das einmal nicht binnen 0,4 s
/// antwortet, ließe ihn sonst verschwinden, und Franks Antwort fiele weg (danach käme dieselbe Ansage noch einmal).
let KARENZ_DURCHGAENGE = 3
let LOG_MAX: UInt64 = 1_000_000

func log(_ s: String) {
    let f = DateFormatter(); f.dateFormat = "dd.MM. HH:mm:ss"
    FileHandle.standardError.write("[\(f.string(from: Date()))] \(s)\n".data(using: .utf8)!)
}

// MARK: - Zugang und Einmaligkeit

func relayZugang() -> (host: String, token: String)? {
    let pfad = NSHomeDirectory() + "/SK/Jarvis/relay.properties"
    guard let text = try? String(contentsOfFile: pfad, encoding: .utf8) else { return nil }
    var werte: [String: String] = [:]
    for zeile in text.split(separator: "\n") {
        let z = zeile.trimmingCharacters(in: .whitespaces)
        if z.hasPrefix("#") { continue }
        guard let gleich = z.firstIndex(of: "=") else { continue }
        werte[z[..<gleich].trimmingCharacters(in: .whitespaces)] = z[z.index(after: gleich)...].trimmingCharacters(in: .whitespaces)
    }
    guard let h = werte["host"], let t = werte["token"], !h.isEmpty, !t.isEmpty else { return nil }
    return (h, t)
}

/// Nur ein Wächter je Anmeldung: Die Schleife in starten.command könnte sonst doppelt laufen (zweimal eingerichtet).
func sperreHolen() -> Bool {
    let ordner = NSHomeDirectory() + "/Library/Application Support/JarvisFernsteuerung"
    try? FileManager.default.createDirectory(atPath: ordner, withIntermediateDirectories: true)
    let fd = open(ordner + "/dialogwaechter.sperre", O_CREAT | O_RDWR, 0o600)
    return fd >= 0 && flock(fd, LOCK_EX | LOCK_NB) == 0
}

/// Eigene Adresse im WireGuard-Tunnel (10.8.0.x): Daran ordnet Jarvis den Rechner seinem Fernwartungsziel zu.
func tunnelAdresse() -> String {
    var liste: UnsafeMutablePointer<ifaddrs>?
    guard getifaddrs(&liste) == 0, let erste = liste else { return "" }
    defer { freeifaddrs(liste) }
    var zeiger: UnsafeMutablePointer<ifaddrs>? = erste
    while let z = zeiger {
        if let a = z.pointee.ifa_addr, a.pointee.sa_family == UInt8(AF_INET) {
            var name = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(a, socklen_t(a.pointee.sa_len), &name, socklen_t(name.count), nil, 0, NI_NUMERICHOST) == 0 {
                let ip = String(cString: name)
                if ip.hasPrefix("10.8.0.") { return ip }
            }
        }
        zeiger = z.pointee.ifa_next
    }
    return ""
}

func rechnerName() -> String { Host.current().localizedName ?? "Mac" }

func gesperrt() -> Bool {
    guard let d = CGSessionCopyCurrentDictionary() as? [String: Any] else { return false }
    return (d["CGSSessionScreenIsLocked"] as? Int ?? 0) == 1
}

// MARK: - Erkennung

struct Dialog: Equatable {
    var id: String
    var programm: String
    var titel: String
    var hinweis: String
    var beschreibung: String
    /// "" = normal über die Fernwartung bedienbar; "kennwort" = Kennwortabfrage des Systems; "system" = geschützter Systemdialog;
    /// "kennwort_app" = ein Programm fragt ein Kennwort ab (Frank gibt es selbst ein, Jarvis überträgt es nie).
    var schutz: String

    var json: [String: Any] {
        ["id": id, "programm": programm, "titel": titel, "hinweis": hinweis, "beschreibung": beschreibung, "schutz": schutz]
    }
}

/// Systemprozesse, deren Fenster immer eine Bestätigung verlangen und deren Inhalt der Wächter nicht liest.
let GESCHUETZT: [String: (schutz: String, beschreibung: String)] = [
    "SecurityAgent": ("kennwort", "eine Kennwortabfrage von macOS"),
    "coreautha": ("kennwort", "eine Anmeldung mit Kennwort oder Touch ID"),
    "UserNotificationCenter": ("system", "eine Sicherheits- oder Systemabfrage von macOS"),
    "universalAccessAuthWarn": ("system", "eine Freigabe für die Bedienungshilfen"),
    "CoreServicesUIAgent": ("system", "eine Sicherheitsabfrage von macOS zum Öffnen eines Programms"),
]

/// Ohne eigene Dialoge (Systemoberfläche, Mitteilungen, Fernwartung selbst).
let UEBERGEHEN: Set<String> = ["Window Server", "Dock", "Control Center", "Kontrollzentrum", "Notification Center", "NotificationCenter",
    "Mitteilungszentrale", "Spotlight", "SystemUIServer", "TextInputMenuAgent", "WindowManager", "Wallpaper", "loginwindow",
    "screencaptureui", "Screenshot", "Bildschirmfoto", "jarvis-fernsteuerung", "jarvis-dialogwaechter", "AutoFill", "CursorUIViewService"]

let SKRIPT_PROGRAMME: Set<String> = ["System Events", "System-Events", "osascript", "Script Editor", "Skripteditor", "Skript-Editor", "Script Menu", "AppleScript Utility"]
let SKRIPT_KENNUNGEN: Set<String> = ["com.apple.systemevents", "com.apple.ScriptEditor2", "com.apple.osascript"]

let VERTRAULICH = try! NSRegularExpression(pattern: "(?i)passw|kennwort|\\bpin\\b|token|geheim|secret|api[- ]?key|zugangsdaten|anmeldedaten|code\\s*:|tan\\b|iban")

func ax(_ e: AXUIElement, _ attr: String) -> CFTypeRef? {
    var v: CFTypeRef?
    return AXUIElementCopyAttributeValue(e, attr as CFString, &v) == .success ? v : nil
}
func axText(_ e: AXUIElement, _ attr: String) -> String { (ax(e, attr) as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "" }
func axKinder(_ e: AXUIElement) -> [AXUIElement] { (ax(e, kAXChildrenAttribute) as? [AXUIElement]) ?? [] }

/// Stabile Kennung (FNV-1a): Swifts Hasher wechselt je Prozessstart, ein neu gestarteter Wächter meldete sonst alles neu.
func fnv(_ s: String) -> String {
    var h: UInt64 = 0xcbf29ce484222325
    for b in s.utf8 { h ^= UInt64(b); h = h &* 0x100000001b3 }
    return String(h, radix: 36)
}

struct Inhalt { var knoepfe: [String] = []; var texte: [String] = []; var geheim = false; var browser = false }

let FENSTERKNOEPFE: Set<String> = ["AXCloseButton", "AXMinimizeButton", "AXZoomButton", "AXFullScreenButton", "AXToolbarButton"]

func durchsuchen(_ e: AXUIElement, _ tiefe: Int, _ inhalt: inout Inhalt, _ zaehler: inout Int) {
    zaehler += 1
    if zaehler > 250 || tiefe > 6 { return }
    let rolle = axText(e, kAXRoleAttribute)
    let unter = axText(e, kAXSubroleAttribute)
    switch rolle {
    case "AXButton":
        if !FENSTERKNOEPFE.contains(unter) {
            let t = axText(e, kAXTitleAttribute).isEmpty ? axText(e, kAXDescriptionAttribute) : axText(e, kAXTitleAttribute)
            if !t.isEmpty { inhalt.knoepfe.append(t) }
        }
    case "AXStaticText":
        let t = axText(e, kAXValueAttribute)
        if !t.isEmpty { inhalt.texte.append(t) }
    case "AXSecureTextField": inhalt.geheim = true
    case "AXTextField": if unter == "AXSecureTextField" { inhalt.geheim = true }
    case "AXBrowser", "AXOutline": inhalt.browser = true
    case "AXSheet": return  // eigene Prüfung als Sheet
    default: break
    }
    for k in axKinder(e) { durchsuchen(k, tiefe + 1, &inhalt, &zaehler) }
}

func beschreibung(programm: String, skript: Bool, titel: String, text: String) -> (programm: String, beschreibung: String) {
    // Skript-Dialoge (update-launcher.sh, rebuild-overlay.sh): Das Programm steht im Titel „<Name> aktualisieren“.
    if skript {
        for (endung, art) in [(" aktualisieren", "die Aktualisierung"), (" installieren", "die Installation")] where titel.hasSuffix(endung) {
            let name = String(titel.dropLast(endung.count)).trimmingCharacters(in: .whitespaces)
            if !name.isEmpty { return (name, "\(art) von \(name)") }
        }
        return ("ein Skript", titel.isEmpty ? "ein Skript-Dialog" : "ein Skript-Dialog „\(titel)“")
    }
    let alles = (titel + " " + text).lowercased()
    if alles.contains("install") { return (programm, "eine Installation in \(programm)") }
    if alles.contains("aktualisier") || alles.contains("update") { return (programm, "eine Aktualisierung in \(programm)") }
    return (programm, "ein Dialog von \(programm)")
}

func pruefen(_ k: AXUIElement, pid: pid_t, programm: String, skript: Bool, fensterTitel: String, art: String) -> Dialog? {
    var inhalt = Inhalt(); var zaehler = 0
    for kind in axKinder(k) { durchsuchen(kind, 1, &inhalt, &zaehler) }
    // Sichern/Öffnen-Fenster, Dialoge ohne echte Schaltfläche (Info-Fenster, Werkzeugpaletten) zählen nicht.
    guard !inhalt.browser, !inhalt.knoepfe.isEmpty else { return nil }
    let titel = axText(k, kAXTitleAttribute).isEmpty ? fensterTitel : axText(k, kAXTitleAttribute)
    // NSAlert: der Fenstertitel ist leer, die Frage steht im ersten Text.
    let ersterText = inhalt.texte.first ?? ""
    let ueberschrift = titel.isEmpty ? ersterText : titel
    guard !ueberschrift.isEmpty || inhalt.knoepfe.count >= 2 else { return nil }
    // Den Titel nicht noch einmal als Hinweis (Skript-Dialoge wiederholen ihn als Text).
    let rest = (titel.isEmpty ? Array(inhalt.texte.dropFirst()) : inhalt.texte).filter { $0 != ueberschrift }.joined(separator: " ")
    let vertraulich = inhalt.geheim || VERTRAULICH.firstMatch(in: ueberschrift + " " + rest, range: NSRange(location: 0, length: (ueberschrift + " " + rest).utf16.count)) != nil
    var hinweis = vertraulich ? "" : rest.replacingOccurrences(of: "\n", with: " ")
    if hinweis.count > HINWEIS_MAX { hinweis = String(hinweis.prefix(HINWEIS_MAX - 1)) + "…" }
    let zeigTitel = (inhalt.geheim || VERTRAULICH.firstMatch(in: ueberschrift, range: NSRange(location: 0, length: ueberschrift.utf16.count)) != nil) ? "" : String(ueberschrift.prefix(120))
    let (prog, satz) = beschreibung(programm: programm, skript: skript, titel: zeigTitel, text: hinweis)
    // Ohne Position: Verschiebt Frank den Dialog (etwa per Fernwartung), bleibt es derselbe.
    let id = "m\(pid)-" + fnv("\(art)|\(ueberschrift)|\(inhalt.knoepfe.joined(separator: ","))")
    return Dialog(id: id, programm: prog, titel: zeigTitel, hinweis: hinweis, beschreibung: satz, schutz: inhalt.geheim ? "kennwort_app" : "")
}

func erkennen() -> [Dialog] {
    let liste = (CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]]) ?? []
    var ergebnis: [Dialog] = []
    var pids: [pid_t: String] = [:]
    for w in liste {
        guard let pid = w[kCGWindowOwnerPID as String] as? pid_t else { continue }
        let besitzer = w[kCGWindowOwnerName as String] as? String ?? ""
        let rahmen = (w[kCGWindowBounds as String] as? [String: CGFloat]) ?? [:]
        let breite = rahmen["Width"] ?? 0, hoehe = rahmen["Height"] ?? 0
        let alpha = w[kCGWindowAlpha as String] as? Double ?? 1
        guard breite >= 120, hoehe >= 60, alpha > 0.05 else { continue }
        if let g = GESCHUETZT[besitzer] {
            let nummer = w[kCGWindowNumber as String] as? Int ?? 0
            ergebnis.append(Dialog(id: "s\(pid)-\(nummer)", programm: "macOS", titel: "", hinweis: "", beschreibung: g.beschreibung, schutz: g.schutz))
            continue
        }
        let ebene = w[kCGWindowLayer as String] as? Int ?? 0
        if ebene >= 0 && ebene <= 20 && !UEBERGEHEN.contains(besitzer) { pids[pid] = besitzer }
    }
    // Ein geschützter Prozess zeigt oft mehrere Fenster (Schatten, Rahmen): nur eins je Prozess melden.
    var gesehen = Set<String>()
    ergebnis = ergebnis.filter { gesehen.insert(String($0.id.split(separator: "-").first ?? "")).inserted }
    guard AXIsProcessTrusted() else { return ergebnis }
    for (pid, besitzer) in pids {
        let laufend = NSRunningApplication(processIdentifier: pid)
        let programm = laufend?.localizedName ?? besitzer
        let skript = SKRIPT_PROGRAMME.contains(programm) || SKRIPT_PROGRAMME.contains(besitzer) || SKRIPT_KENNUNGEN.contains(laufend?.bundleIdentifier ?? "")
        let app = AXUIElementCreateApplication(pid)
        // Ein hängendes Programm darf den Durchgang nicht aufhalten.
        AXUIElementSetMessagingTimeout(app, 0.4)
        for fenster in (ax(app, kAXWindowsAttribute) as? [AXUIElement]) ?? [] {
            if (ax(fenster, kAXMinimizedAttribute) as? Bool) == true { continue }
            let unter = axText(fenster, kAXSubroleAttribute)
            let modal = (ax(fenster, kAXModalAttribute) as? Bool) == true
            let fensterTitel = axText(fenster, kAXTitleAttribute)
            if unter == "AXDialog" || unter == "AXSystemDialog" || modal {
                if let d = pruefen(fenster, pid: pid, programm: programm, skript: skript, fensterTitel: fensterTitel, art: unter) { ergebnis.append(d) }
            }
            for kind in axKinder(fenster) where axText(kind, kAXRoleAttribute) == "AXSheet" {
                if let d = pruefen(kind, pid: pid, programm: programm, skript: skript, fensterTitel: fensterTitel, art: "AXSheet") { ergebnis.append(d) }
            }
        }
    }
    return ergebnis
}

// MARK: - Senden

func senden(_ zugang: (host: String, token: String), _ rumpf: [String: Any]) -> Bool {
    guard let url = URL(string: "https://\(zugang.host)/pc/dialoge"), let daten = try? JSONSerialization.data(withJSONObject: rumpf) else { return false }
    var anfrage = URLRequest(url: url, timeoutInterval: 10)
    anfrage.httpMethod = "POST"
    anfrage.httpBody = daten
    anfrage.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
    anfrage.setValue(zugang.token, forHTTPHeaderField: "X-Jarvis-Token")
    let fertig = DispatchSemaphore(value: 0)
    var ok = false
    URLSession.shared.dataTask(with: anfrage) { _, antwort, fehler in
        ok = (antwort as? HTTPURLResponse)?.statusCode == 200
        if !ok && !letzterFehlerGemeldet { log("Senden gescheitert: \((antwort as? HTTPURLResponse)?.statusCode ?? 0) \(fehler?.localizedDescription ?? "")") }
        fertig.signal()
    }.resume()
    _ = fertig.wait(timeout: .now() + 15)
    return ok
}

// MARK: - Hauptschleife

// Prüfmodus: einmal erkennen und ausgeben, nichts senden (`jarvis-dialogwaechter --einmal`).
if CommandLine.arguments.contains("--einmal") {
    let d = erkennen()
    print("Bedienungshilfen: \(AXIsProcessTrusted()), gesperrt: \(gesperrt()), Tunnel: \(tunnelAdresse())")
    for x in d { print(String(data: try! JSONSerialization.data(withJSONObject: x.json), encoding: .utf8)!) }
    exit(0)
}
guard sperreHolen() else { log("Läuft bereits, beende mich."); exit(0) }
guard let zugang = relayZugang() else { log("Kein Zugang in ~/SK/Jarvis/relay.properties"); sleep(60); exit(1) }
let eigeneDatei = CommandLine.arguments[0]
let eigenerStand = (try? FileManager.default.attributesOfItem(atPath: eigeneDatei)[.modificationDate] as? Date) ?? nil
log("Gestartet, Bedienungshilfen: \(AXIsProcessTrusted() ? "ja" : "nein"), Tunnel: \(tunnelAdresse())")

var ersteSicht: [String: Date] = [:]
/// Zuletzt gesehener Dialog und wie viele Durchgänge er seither fehlt (Karenz).
var bekannt: [String: (dialog: Dialog, fehlt: Int)] = [:]
var zuletztZeit = Date.distantPast
var zuletztStand = ""
var naechsterVersuch = Date.distantPast
var fehlerPause: Double = 5
var letzterFehlerGemeldet = false
let gestartet = Date()

/// stderr hängt starten.command mit >> an: über LOG_MAX leeren, sonst wächst die Datei ohne Grenze.
func logBegrenzen() {
    var st = stat()
    if fstat(2, &st) == 0, (st.st_mode & S_IFMT) == S_IFREG, UInt64(st.st_size) > LOG_MAX { _ = ftruncate(2, 0) }
}

while true {
    autoreleasepool {
        let jetzt = Date()
        let gefunden = erkennen()
        // Karenz: Ein gesehener Dialog bleibt, bis er KARENZ_DURCHGAENGE Durchgänge in Folge fehlt.
        let ids = Set(gefunden.map { $0.id })
        for d in gefunden { bekannt[d.id] = (d, 0) }
        for (id, e) in bekannt where !ids.contains(id) { bekannt[id] = (e.dialog, e.fehlt + 1) }
        bekannt = bekannt.filter { $0.value.fehlt <= KARENZ_DURCHGAENGE }
        ersteSicht = ersteSicht.filter { bekannt[$0.key] != nil }
        for id in bekannt.keys where ersteSicht[id] == nil { ersteSicht[id] = jetzt }
        // Verweildauer: erst melden, wenn ein Dialog seit VERWEIL_S offen ist.
        let gemeldet = bekannt.values.map { $0.dialog }.filter { jetzt.timeIntervalSince(ersteSicht[$0.id]!) >= VERWEIL_S }.sorted { $0.id < $1.id }
        let istGesperrt = gesperrt()
        let stand = gemeldet.map { "\($0.id)|\($0.titel)|\($0.hinweis)" }.joined(separator: "\n") + "|\(istGesperrt)"
        let adresse = tunnelAdresse()
        // Nach dem Start erst senden, wenn offene Dialoge ihre Verweildauer erreicht haben: Ein leerer Erststand
        // nähme beim Relay Franks Antworten weg, und dieselben Dialoge würden neu angesagt.
        let eingeschwungen = jetzt.timeIntervalSince(gestartet) >= VERWEIL_S + ABSTAND_S * Double(KARENZ_DURCHGAENGE)
        if eingeschwungen, !adresse.isEmpty, jetzt >= naechsterVersuch, stand != zuletztStand || jetzt.timeIntervalSince(zuletztZeit) >= PULS_S {
            let rumpf: [String: Any] = ["adresse": adresse, "name": rechnerName(), "system": "mac", "gesperrt": istGesperrt,
                                        "ax": AXIsProcessTrusted(), "puls_s": Int(PULS_S), "dialoge": gemeldet.map { $0.json }]
            if senden(zugang, rumpf) {
                if stand != zuletztStand { log("Stand: \(gemeldet.count) Dialog(e)\(gemeldet.isEmpty ? "" : ": " + gemeldet.map { "\($0.programm) [\($0.schutz)]" }.joined(separator: ", "))") }
                if letzterFehlerGemeldet { log("Relay wieder erreichbar") }
                zuletztStand = stand; zuletztZeit = jetzt; fehlerPause = 5; letzterFehlerGemeldet = false
            } else {
                // Wiederholen mit wachsender Pause (5 s bis PULS_S); protokolliert wird nur der erste Fehler einer Reihe.
                naechsterVersuch = jetzt.addingTimeInterval(fehlerPause)
                fehlerPause = min(PULS_S, fehlerPause * 2)
                letzterFehlerGemeldet = true
            }
        }
        logBegrenzen()
        // Neue Fassung (bauen.sh): beenden, die Schleife in starten.command startet die neue.
        if let s = eigenerStand, let neu = (try? FileManager.default.attributesOfItem(atPath: eigeneDatei)[.modificationDate] as? Date) ?? nil, neu != s {
            log("Neue Fassung, Neustart"); exit(0)
        }
    }
    Thread.sleep(forTimeInterval: ABSTAND_S)
}
