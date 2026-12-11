import Foundation
import Observation

/// Dynamisches Design in Echtzeit (wie am Handy ab 1.8.1045): liest die Ausgabe des Gestalters, während sie entsteht. Jeder
/// vollständig geschriebene Baustein der components-Liste kommt einzeln in `bausteine` (Klammern und Zeichenketten werden
/// mitgezählt, unfertige Bausteine nie gelesen). Läuft im Strom des Modells, deshalb mit Sperre statt auf dem Hauptfaden.
final class A2uiStrom: @unchecked Sendable {
    private let sperre = NSLock()
    /// UTF-8-Bytes: Alle Strukturzeichen von JSON sind ASCII, Mehrbyte-Zeichen stehen nur in Zeichenketten.
    private var roh: [UInt8] = []
    private var pos = 0
    private var gefunden = false
    private var tiefe = 0
    private var imText = false
    private var flucht = false
    private var objAb = -1
    private var zu = false
    private var liste: [Any] = []

    /// Die bisher vollständigen Bausteine (Kopie, sicher für den Aufrufer).
    var bausteine: [Any] { sperre.withLock { liste } }

    /// Hängt ein Stück an; true = mindestens ein Baustein ist neu vollständig.
    func neu(_ delta: String) -> Bool {
        sperre.withLock {
            if zu { return false }
            roh.append(contentsOf: Array(delta.utf8))
            if !gefunden {
                guard let k = Self.suche(Array("\"components\"".utf8), in: roh, ab: 0),
                      let klammer = roh[k...].firstIndex(of: UInt8(ascii: "[")) else { return false }
                gefunden = true
                pos = klammer + 1
            }
            var neu = false
            while pos < roh.count && !zu {
                let c = roh[pos]
                if imText {
                    if flucht { flucht = false } else if c == UInt8(ascii: "\\") { flucht = true } else if c == UInt8(ascii: "\"") { imText = false }
                } else {
                    switch c {
                    case UInt8(ascii: "\""): imText = true
                    case UInt8(ascii: "{"), UInt8(ascii: "["):
                        if tiefe == 0 && c == UInt8(ascii: "{") { objAb = pos }
                        tiefe += 1
                    case UInt8(ascii: "}"), UInt8(ascii: "]"):
                        if tiefe == 0 { zu = true } else {
                            tiefe -= 1
                            if tiefe == 0 && c == UInt8(ascii: "}") && objAb >= 0 {
                                if let o = try? JSONSerialization.jsonObject(with: Data(roh[objAb...pos])) as? [String: Any] { liste.append(o); neu = true }
                                objAb = -1
                            }
                        }
                    default: break
                    }
                }
                pos += 1
            }
            return neu
        }
    }

    private static func suche(_ muster: [UInt8], in d: [UInt8], ab: Int) -> Int? {
        guard d.count >= muster.count else { return nil }
        var i = ab
        while i + muster.count <= d.count {
            if d[i] == muster[0] && Array(d[i..<(i + muster.count)]) == muster { return i }
            i += 1
        }
        return nil
    }
}

/// Die entstehende Oberfläche einer Antwort: wächst mit jedem fertigen Baustein des Gestalters (`zeige`), bis das geprüfte
/// Endlayout an der Nachricht hängt. Nur im Speicher, nie gespeichert.
@MainActor @Observable
final class A2uiEntwurf {
    let beginn: Date
    /// true = früh gestartet, parallel zum Schreiben der Antwort (zeigt dann nur Daten, der Text bleibt offen).
    let frueh: Bool
    private(set) var wurzel: A2uiLayout.Knoten?
    private(set) var bausteine = 0
    private(set) var ersterBausteinAm: Date?
    /// Der Gestalter ist fertig (mit Endstand) oder ohne Layout geendet: keine Fortschrittsanzeige mehr.
    private(set) var fertig = false
    private(set) var ohneLayout = false

    init(beginn: Date = Date(), frueh: Bool) { self.beginn = beginn; self.frueh = frueh }

    func zeige(_ w: A2uiLayout.Knoten, _ anzahl: Int) {
        // Zwischenstände kommen über eigene Aufgaben auf den Hauptfaden: ein älterer, später eintreffender überschreibt nie einen neueren.
        guard !fertig, anzahl >= bausteine else { return }
        if ersterBausteinAm == nil { ersterBausteinAm = Date() }
        wurzel = w
        bausteine = anzahl
    }

    func abschliessen(_ endstand: A2uiLayout.Knoten?, _ anzahl: Int) {
        if let endstand {
            if ersterBausteinAm == nil { ersterBausteinAm = Date() }
            wurzel = endstand
            bausteine = Swift.max(bausteine, anzahl)
        } else { ohneLayout = true }
        fertig = true
    }
}
