using UpdateZentrale.Models;

namespace UpdateZentrale.Providers;

/// <summary>
/// One implementation per update mechanism. A new program in programs.json only needs an existing
/// "art" value -- code changes are reserved for genuinely new mechanisms.
/// </summary>
/// <summary>
/// Franks Knopf „Manuell starten“ auf den Karten der Gruppe „Eigene Werkzeuge“: solange er läuft, ist
/// <see cref="Manuell"/> gesetzt. Die Sitzungskarten (KI-Modelle, Konsolidierer, Optimierer, Portierer, Jarvis-Verteilung) geben ihrem Skript
/// dann <c>--manuell</c> mit und starten ohne Intervall, Ruhezeit und Fehlerpause; laufende Sitzungen und der atomare
/// Anspruch gelten weiter. Gegenstück zu <c>Laufart</c> in der Mac-Zentrale.
/// </summary>
public static class Laufart
{
    private static readonly AsyncLocal<bool> _manuell = new();

    public static bool Manuell { get => _manuell.Value; set => _manuell.Value = value; }

    /// <summary>Der Befehl für <c>&lt;skript&gt; starten</c>, je nach Laufart.</summary>
    public static string StartBefehl => Manuell ? "starten --manuell" : "starten";
}

public interface IAktualisierer
{
    /// <summary>Value of the catalog field "art" this implementation serves.</summary>
    string Art { get; }

    Task<PruefErgebnis> PruefenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch);

    Task<PruefErgebnis> AktualisierenAsync(ProgrammEintrag eintrag, IProgress<string> protokoll, CancellationToken abbruch);

    /// <summary>
    /// Whatever must change when an update really arrived -- read before and after a run and then
    /// compared. An exit code of 0 is only the installer's own claim; this is the evidence.
    ///
    /// What that is depends on the mechanism: a version number where one exists, the write time of
    /// the built exe for the repo scripts, the pending list for tools without a version. Returning
    /// an empty string means "cannot tell", and the run is then reported as unverified rather than
    /// as success.
    /// </summary>
    Task<string> FingerabdruckAsync(ProgrammEintrag eintrag, CancellationToken abbruch);
}
