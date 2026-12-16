import Foundation

/// Prueft, ob ein Programm nach einem abgebrochenen Update noch vollstaendig da ist. Ein Cask-Wechsel,
/// der mitten im Verschieben endet, laesst sonst eine fehlende oder leere App zurueck, und die Karte
/// meldet nur "Zeitlimit".
enum Programmpruefung {

    /// Nil = vollstaendig (oder nichts zu pruefen); sonst was fehlt, als Satz fuer die Meldung.
    /// `pfadVorLauf`: der vor dem Update wirksame Pfad. Fehlt die Datei danach, faellt exePfadWirksam auf den
    /// Katalog-Pfad zurueck, und die Meldung naennte einen Ort, an dem das Programm nie lag. Ein jetzt
    /// vorhandener Pfad geht vor: das Update kann das Programm an einen anderen Katalog-Ort gelegt haben.
    static func vollstaendig(_ eintrag: ProgrammEintrag, pfadVorLauf: String? = nil) -> String? {
        let fm = FileManager.default
        let ziel = fm.fileExists(atPath: eintrag.zielPfad) ? eintrag.zielPfad : (pfadVorLauf ?? eintrag.zielPfad)
        guard !ziel.istLeer else { return nil }
        guard fm.fileExists(atPath: ziel) else {
            return "\(eintrag.name) fehlt nach dem Update (\(ziel)) – bitte neu installieren."
        }
        guard eintrag.istAppBuendel else {
            // Homebrew-Formeln und ~/.local/bin sind Symlinks, und attributesOfItem misst den Link selbst (seine
            // Pfadlaenge), nie das Ziel: gemessen wird deshalb die Datei, auf die er zeigt (Windows 1.3.139).
            let echt = URL(fileURLWithPath: ziel).resolvingSymlinksInPath().path
            let groesse = (try? fm.attributesOfItem(atPath: echt)[.size] as? NSNumber)?.int64Value ?? 0
            var ordner: ObjCBool = false
            if fm.fileExists(atPath: ziel, isDirectory: &ordner), !ordner.boolValue,
               groesse == 0 || !fm.isExecutableFile(atPath: ziel) {
                return "\(eintrag.name) ist nach dem Update unvollständig (\(ziel) ist leer oder nicht ausführbar) – bitte neu installieren."
            }
            return nil
        }
        let plist = (ziel as NSString).appendingPathComponent("Contents/Info.plist")
        guard let info = NSDictionary(contentsOfFile: plist),
              let programm = info["CFBundleExecutable"] as? String, !programm.istLeer else {
            return "\(eintrag.name) ist nach dem Update unvollständig (Info.plist fehlt oder ist leer) – bitte neu installieren."
        }
        let datei = (ziel as NSString).appendingPathComponent("Contents/MacOS/" + programm)
        guard fm.isExecutableFile(atPath: datei) else {
            return "\(eintrag.name) ist nach dem Update unvollständig (Programmdatei \(programm) fehlt) – bitte neu installieren."
        }
        return nil
    }
}
