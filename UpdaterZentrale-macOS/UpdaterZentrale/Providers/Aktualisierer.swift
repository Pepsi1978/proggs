import Foundation

/// Sammelt die Protokollzeilen eines Laufs und reicht sie zur Anzeige weiter.
/// Gegenstueck zu `IProgress<string>` aus der Windows-Fassung.
final class Fortschritt: @unchecked Sendable {
    private let melden: @Sendable (String) -> Void

    init(_ melden: @escaping @Sendable (String) -> Void) { self.melden = melden }

    func berichte(_ zeile: String) {
        guard !zeile.istLeer else { return }
        melden(zeile)
    }
}

/// Eine Umsetzung je Update-Mechanismus. 1:1-Port von Providers/IAktualisierer.cs.
///
/// Ein neues Programm in programs.json braucht nur einen vorhandenen `art`-Wert -- Code-Aenderungen
/// bleiben wirklich neuen Mechanismen vorbehalten.
protocol Aktualisierer: Sendable {
    /// Der Wert des Katalogfeldes "art", den diese Umsetzung bedient.
    var art: String { get }

    func pruefen(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis

    func aktualisieren(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> PruefErgebnis

    /// Was sich geaendert haben MUSS, wenn ein Update wirklich angekommen ist -- vor und nach dem
    /// Lauf gelesen und dann verglichen. Ein Exit-Code 0 ist nur die Behauptung des Installers;
    /// das hier ist der Beweis.
    ///
    /// Was das ist, haengt vom Mechanismus ab: die Version, wo es eine gibt; die Schreibzeit der
    /// gebauten Programmdatei bei den Repo-Skripten; die Liste der offenen Pakete bei
    /// Werkzeugen ohne Version. Eine leere Rueckgabe heisst "nicht feststellbar" -- der Lauf gilt dann
    /// als nicht verifiziert statt als Erfolg.
    func fingerabdruck(_ eintrag: ProgrammEintrag) async -> String

    /// Laeuft nach dem Ja zum Beenden, aber VOR dem Beenden: laedt schon herunter, was ohne Eingriff
    /// in die installierte App geht. So bleibt die App waehrend eines langen Downloads offen.
    /// - Returns: nil = weiter; sonst der Grund, warum das Update hier endet (App bleibt offen).
    func vorbereiten(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> String?
}

/// Franks Knopf „Manuell starten“ auf den Karten der Gruppe „Eigene Werkzeuge“: Solange er laeuft, ist `manuell` gesetzt.
/// Die Sitzungskarten (KI-Modelle, Konsolidierer, Optimierer, Portierer, Jarvis-Verteilung) geben ihrem Skript dann `--manuell` mit und
/// starten ohne Intervall, Ruhezeit und Fehlerpause. Laufende Sitzungen und der atomare Anspruch gelten weiter.
enum Laufart {
    @TaskLocal static var manuell = false

    /// Einzelner Start aus Jarvis („Manuelle Updates“): Homebrew-Katalog vor der Vorpruefung auffrischen. Das tut sonst nur die
    /// Gesamtpruefung, und `brew info` laese einen womoeglich Tage alten Tap und meldete faelschlich „aktuell“.
    @TaskLocal static var frischerKatalog = false

    /// Die Argumente fuer `<skript> starten`, je nach Laufart.
    static var startArgumente: [String] { manuell ? ["starten", "--manuell"] : ["starten"] }
}

extension Aktualisierer {
    func vorbereiten(_ eintrag: ProgrammEintrag, _ protokoll: Fortschritt) async -> String? { nil }
}
