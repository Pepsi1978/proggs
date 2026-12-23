import AppKit
import Foundation
import ImageIO

/// Ein Projekt des CAD Skills auf diesem Rechner (Ordner unter ~/3D-Druck mit modell.mjs).
struct CadProjekt: Identifiable, Sendable {
    let ordner: URL
    let name: String
    let material: String
    let geaendert: Date
    /// DRUCKER-ID aus auftrag.json; leer = nur auf diesem Rechner.
    let druckerId: String
    /// Stand der Vorschau: Rechnet der CAD Skill sie neu, lädt die Kachel sie frisch.
    let bildStand: Date?
    var id: String { ordner.path }

    /// Schräge Ansicht aus vorschau.png (links oben in den Ansichten), verkleinert; nil ohne Vorschau.
    func bild(_ hoehe: Int) -> CGImage? {
        guard let q = CGImageSourceCreateWithURL(ordner.appendingPathComponent("vorschau.png") as CFURL, nil),
              let e = CGImageSourceCopyPropertiesAtIndex(q, 0, nil) as? [CFString: Any],
              let b = (e[kCGImagePropertyPixelWidth] as? NSNumber)?.doubleValue, let h = (e[kCGImagePropertyPixelHeight] as? NSNumber)?.doubleValue, b > 0, h > 0 else { return nil }
        // Zwei Zeilen: Die ganze Vorschau braucht die doppelte Kachelhöhe.
        let kante = min(max(b, h), max(b / h, 1) * Double(hoehe * 2))
        let wahl: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: kante, kCGImageSourceShouldCacheImmediately: true]
        guard let ganz = CGImageSourceCreateThumbnailAtIndex(q, 0, wahl as CFDictionary) else { return nil }
        // Acht Ansichten (vier nebeneinander) ab CAD Skill 2.0, davor vier (zwei nebeneinander).
        let spalten = b > h * 1.7 ? 4 : 2
        return ganz.cropping(to: CGRect(x: 0, y: 0, width: ganz.width / spalten, height: ganz.height / 2))
    }
}

/// Projekte, die der CAD Skill im CLI auf diesem Rechner angelegt hat, und der Start ihrer Maß-Seite (seite.mjs), wie JarvisWindows ab 1.0.71.
/// Die Seite rechnet, gleicht mit dem Drucker-Skill im Handy ab und übergibt an PrusaSlicer; Jarvis öffnet sie nur.
enum CadProjekte {
    private static var wurzel: URL {
        if let w = ProcessInfo.processInfo.environment["CAD_SKILL_PROJEKTE"], !w.isEmpty { return URL(fileURLWithPath: w) }
        return Pfade.heim.appendingPathComponent("3D-Druck")
    }

    /// Ein Skript des CAD Skills auf diesem Mac; nil, wenn er fehlt.
    static func skript(_ name: String) -> URL? {
        ["proggs/OpenLauncher/Profiles/ClaudeCode/standard/skills", ".claude/skills", ".agents/skills"]
            .map { Pfade.heim.appendingPathComponent($0 + "/cad-skill/scripts/" + name) }
            .first { FileManager.default.fileExists(atPath: $0.path) }
    }

    private static func zeit(_ u: URL) -> Date? { (try? FileManager.default.attributesOfItem(atPath: u.path))?[.modificationDate] as? Date }

    /// Alle Projekte, das zuletzt geänderte zuerst.
    static func alle() -> [CadProjekt] {
        ((try? FileManager.default.contentsOfDirectory(at: wurzel, includingPropertiesForKeys: nil)) ?? [])
            .filter { FileManager.default.fileExists(atPath: $0.appendingPathComponent("modell.mjs").path) }
            .map(lesen).sorted { $0.geaendert > $1.geaendert }
    }

    private static let nameMuster = try! NSRegularExpression(pattern: #"export const name = "((?:[^"\\]|\\.)*)""#)

    private static func lesen(_ ordner: URL) -> CadProjekt {
        var name = ordner.lastPathComponent, material = "", id = ""
        if let t = try? String(contentsOf: ordner.appendingPathComponent("modell.mjs"), encoding: .utf8),
           let m = nameMuster.firstMatch(in: t, range: NSRange(t.startIndex..., in: t)), let r = Range(m.range(at: 1), in: t) {
            name = t[r].replacingOccurrences(of: "\\\"", with: "\"")
        }
        if let d = try? Data(contentsOf: ordner.appendingPathComponent("auftrag.json")), let o = JSON.objekt(d) {
            material = ((o["material"] as? String ?? "").components(separatedBy: "@").first ?? "").trimmingCharacters(in: .whitespaces)
            id = (o["drucker_id"] as? String ?? "").trimmingCharacters(in: .whitespaces)
        }
        let stand = ["modell.mjs", "auftrag.json", "werte.json"].compactMap { zeit(ordner.appendingPathComponent($0)) }.max()
        return CadProjekt(ordner: ordner, name: name, material: material, geaendert: stand ?? .distantPast, druckerId: id, bildStand: zeit(ordner.appendingPathComponent("vorschau.png")))
    }

    /// Umgebung für Node-Skripte: Programme aus Homebrew und die Adresse von Jarvis. Jarvis kennt sie selbst; der CAD Skill sucht sie sonst in den
    /// CLI-Konfigurationen, und dort steht sie nicht auf jedem Rechner.
    static func umgebung() async -> [String: String] {
        var u = ProcessInfo.processInfo.environment
        u["PATH"] = "/opt/homebrew/bin:/usr/local/bin:\(Pfade.heim.path)/.local/bin:" + (u["PATH"] ?? "/usr/bin:/bin")
        let adresse = await MainActor.run { Einstellungen.shared.zugang.relay.trimmingCharacters(in: .whitespacesAndNewlines) }
        if !adresse.isEmpty { u["CAD_SKILL_JARVIS_URL"] = adresse }
        return u
    }

    /// Startet die Maß-Seite und öffnet sie im Browser. Liefert nil bei Erfolg, sonst den Grund für Frank.
    static func seiteOeffnen(_ p: CadProjekt) async -> String? {
        guard let skript = skript("seite.mjs") else { return "Der CAD Skill liegt nicht auf diesem Rechner (cad-skill/scripts/seite.mjs fehlt)." }
        let fest = await umgebung()
        // Der Aufruf wartet auch auf den ersten Abgleich mit dem Handy; der Browser öffnet sich danach. Die Frist liegt über den eigenen
        // Zeitlimits von seite.mjs (Teil anlegen 60 s, Abgleich 120 s, Start 8 s): Sonst meldete Jarvis „antwortet nicht“, kurz bevor sie aufgeht.
        let code: Int32? = await withCheckedContinuation { fort in
            let l = Process()
            l.executableURL = URL(fileURLWithPath: "/usr/bin/env")
            l.arguments = ["node", skript.path, p.ordner.path]
            l.environment = fest
            l.currentDirectoryURL = p.ordner
            // Ausgabe nicht umleiten: Der Helfer läuft nach dem Aufruf weiter und hielte die Leitung sonst offen.
            l.standardInput = FileHandle.nullDevice; l.standardOutput = FileHandle.nullDevice; l.standardError = FileHandle.nullDevice
            let zeitAus = SammelPuffer()
            l.terminationHandler = { fort.resume(returning: zeitAus.istGesetzt ? nil : $0.terminationStatus) }
            do { try l.run() } catch { l.terminationHandler = nil; fort.resume(returning: -1); return }
            DispatchQueue.global().asyncAfter(deadline: .now() + 210) { if l.isRunning { zeitAus.setzen(); l.terminate() } }
        }
        let grund: String?
        switch code {
        case 0: grund = nil
        case nil: grund = "Die Maß-Seite antwortet nicht. Bitte den CAD Skill im CLI bitten, sie zu starten."
        case 127: grund = "Node ist auf diesem Rechner nicht installiert (oder nicht im Pfad)."
        default: grund = "Die Maß-Seite von „\(p.name)“ ließ sich nicht starten (modell.mjs fehlerhaft?). Bitte den CAD Skill im CLI bitten, das Projekt zu prüfen."
        }
        log("aktion", "Maß-Seite " + (grund == nil ? "geöffnet" : "nicht geöffnet"), wo: "Drucker-Skill", ergebnis: grund)
        return grund
    }
}
