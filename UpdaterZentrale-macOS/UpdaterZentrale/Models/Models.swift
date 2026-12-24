import Foundation

/// 1:1-Port von Models/ProgrammEintrag.cs, Models/PruefErgebnis.cs und Models/UpdateBericht.cs.
/// Die Feldnamen bleiben deutsch und identisch zur Windows-Fassung, damit programs.json auf beiden
/// Plattformen dasselbe Schema hat und ein Eintrag von Hand uebertragbar bleibt.

// MARK: - Katalog-Eintrag

/// Ein Katalog-Eintrag aus programs.json. Ein neues Programm ist ein weiteres Objekt hier -- nie
/// eine Code-Aenderung -- weshalb jedes anbieter-spezifische Feld auf diesem EINEN Typ liegt statt
/// in einer Klassenhierarchie.
struct ProgrammEintrag: Codable {
    var id: String = ""
    var name: String = ""
    var gruppe: String = "Weitere"
    var beschreibung: String = ""

    /// brew | cli | reposkript
    var art: String = "brew"

    // ---- brew (Gegenstueck zu winget/store unter Windows) ----

    /// Name des Homebrew-Casks, z. B. "iterm2".
    var cask: String?

    /// Name einer Homebrew-Formel (Kommandozeilen-Werkzeug ohne App-Buendel, z. B. "git", "node",
    /// "oven-sh/bun/bun"). Gegenstueck zu den winget-Eintraegen der Programmierumgebung unter
    /// Windows: installierte und verfuegbare Version kommen hier beide aus `brew info --json=v2`.
    var formel: String?

    /// Das App-Buendel, dessen Info.plist die installierte Version traegt.
    /// Ersetzt den Windows-Weg ueber `winget list` bzw. `Get-AppxPackage`: auf dem Mac ist die
    /// Info.plist die Wahrheit, auch wenn die App gar nicht ueber brew installiert wurde.
    var appPfad: String?

    /// Bundle-Kennung, z. B. "com.anthropic.claudefordesktop". Fuer Starten und Beenden.
    var bundleId: String?

    // ---- cli ----

    var exePfad: String = ""

    /// Weitere Orte, an denen dasselbe Programm liegen kann. Dieselbe programs.json laeuft auf
    /// mehreren Rechnern, und dort unterscheiden sich die Installationswege (nativer Installer oder
    /// npm, /opt/homebrew oder /usr/local). Statt den Katalog je Rechner zu gabeln, gewinnt der erste
    /// Pfad, den es wirklich gibt.
    var exePfadAlternativen: [String] = []

    /// Blendet den Eintrag aus, wenn auf diesem Rechner keiner der Pfadkandidaten existiert.
    var ausblendenWennFehlt: Bool = false

    /// Merkmal "vorhanden" fuer Eintraege ohne startbare Programmdatei: Homebrew-Formeln
    /// ("/opt/homebrew/bin/fd") und der OpenCode-Fix-Build (current.json). Zaehlt nur fuer
    /// `aufDiesemRechnerVorhanden` -- nie gestartet, nie als laufend erkannt.
    var vorhandenPfad: String?

    var versionsArgumente: String?
    /// CLI: Argumente des Update-Befehls. Brew-Cask mit manuellem Installer (Windscribe): Argumente,
    /// mit denen der Installer ohne Klick durchlaeuft.
    var updateArgumente: String?
    var pruefArgumente: String?

    /// Exit-Codes der Pruefung, die trotzdem eine gueltige Antwort sind. `rustup check` endet mit
    /// 100, genau wenn Updates anstehen -- ohne das las sich jedes offene Update als Fehler.
    var pruefExitCodes: [Int] = [0]

    /// Erst Zeilen nach der ersten Zeile mit diesem Text zaehlen als geplante Updates.
    var pruefAbschnitt: String?

    /// Regulaerer Ausdruck fuer eine geplante Update-Zeile statt des Pfeils -- fuer Werkzeuge mit
    /// Tabellenausgabe (sdkmanager: "emulator | 36.4.10 | 37.2.12").
    var pruefZeilenMuster: String?

    /// Anderes Programm fuer den Update-Lauf als fuer die Versionsabfrage: die npm-Pakete melden
    /// ihre Version selbst (tsc --version), aktualisiert werden sie aber ueber npm.
    var updateExePfad: String?

    var npmPaket: String?
    /// Klartext-Adresse, deren Inhalt die neueste Version nennt (z. B. das Kimi-CDN "latest").
    var versionsUrl: String?
    var startArgumente: String?

    /// Die Pruefausgabe listet ihre Updates als "alt → neu"; die Pfeile zu zaehlen sagt, wie viele.
    var pfeilZaehlen: Bool = false

    var zeitlimitMinuten: Int = 20

    // ---- reposkript ----

    var repoOrdner: String?
    var skript: String?
    var skriptArgumente: String?
    /// Option des Skripts, die einen Commit direkt aus Git baut (z. B. "--quelle"): genutzt, wenn fremde Arbeit im
    /// geteilten Checkout das Vorspulen blockiert -- dann wird origin/main gebaut, der Arbeitsbaum bleibt unberuehrt.
    var quellArgument: String?

    /// Praefix der Statuszeile des Skripts, z. B. "LAUNCHER_UPDATE_STATUS=".
    /// LEER lassen, wenn das Skript keine solche Zeile ausgibt (rebuild-overlay.sh auf dem Mac):
    /// dann fragt die App selbst vor dem Lauf nach und wertet Exit-Code und Schlusszeile aus.
    var statusPraefix: String?

    /// Quelle der Soll-Version: unter Windows die csproj, auf dem Mac die Info.plist der Quelle.
    var projektDatei: String?

    var dialogWartezeitSekunden: Int = 300

    // ---- Prozesse ----

    var prozesse: [String] = []
    var helferProzesse: [String] = []
    var beendenVorUpdate: Bool = false
    var neuStartenNachUpdate: Bool = false

    var hinweis: String?

    /// Text des Bandes "wird uebernommen" statt des Standards "nach dem Neustart des Programms".
    var uebernahmeText: String?

    /// Veraltet und ohne Wirkung: Hauptversionsspruenge laufen wie jedes andere Update in den
    /// Sammelknoepfen mit. Wird nur noch eingelesen, damit aeltere Kataloge gueltig bleiben.
    var hauptversionNurPerKlick: Bool = false

    /// Erwartete Update-Dauer in Sekunden, bis echte Laeufe gemessen sind (verlauf.jsonl). Ohne sie
    /// steht ein Viertel des Zeitlimits. Ordnet nur den Sammellauf und die Dauer-Sortierung.
    var dauerSchaetzungSekunden: Int?

    /// Immer das letzte Update eines Sammellaufs, nach allen Phasen.
    var zuletzt: Bool = false

    /// Darf im Sammellauf in der parallelen Bahn laufen: ein Selbst-Updater, der nur seinen eigenen
    /// Ordner anfasst und weder Sperre, Baum noch Laufzeit mit einem anderen Eintrag teilt. Bewusst
    /// ausdruecklich statt aus der Befehlszeile geraten.
    var parallel: Bool = false

    /// Ids, die im selben Lauf vorher drankommen muessen (sdkmanager braucht das neue JDK, die
    /// npm-Werkzeuge das neue Node). Ordnet nur einen Lauf, zieht nie ein Update hinein.
    var nach: [String] = []

    /// Regulaerer Ausdruck, dessen Gruppe 1 die installierte Version in der Ausgabe von
    /// `versionsArgumente` ist. Ohne ihn gewinnt das erste "x.y.z".
    var versionsMuster: String?

    /// Dasselbe fuer die Antwort von `versionsUrl`.
    var versionsUrlMuster: String?

    /// Datei, die die installierte Version genauer nennt als die Info.plist, und ihr Muster (Gruppe 1). Android Studio:
    /// product-info.json. Wie unter Windows (1.3.125).
    var versionsDatei: String?
    var versionsDateiMuster: String?

    /// `versionsUrl` ist ein JSON-Manifest mit "url" und "sha512"/"sha256" der Programmdatei
    /// (Antigravity). Scheitert der eigene Download des Werkzeugs, laedt die Zentrale die Datei per
    /// curl -4 selbst, prueft die Pruefsumme und tauscht sie aus.
    var ersatzDownload = false

    /// Neuinstallation eines CLI ueber den eigenen Befehl des Herstellers (Kimi Code: sein install.sh, das
    /// kimi nach ~/.kimi-code legt und den PATH ergaenzt). Auszufuehrendes Programm; `~` und `$HOME` werden
    /// aufgeloest. Nur fuer den Knopf "Installieren", nie fuer ein Update (Windows 1.3.144).
    var installExePfad: String?

    /// Argumente fuer `installExePfad`, wie `updateArgumente` als eine Zeichenkette.
    var installArgumente: String?

    /// Warum dieses Update eine laufende CLI-Sitzung (Claude Code, Codex, ein Terminalfenster)
    /// beenden kann. Gesetzt = die Karte traegt ein ⚠, und das Update laeuft nur ueber den eigenen
    /// Knopf "⚠ CLI-kritische Updates installieren", nie mit den unkritischen.
    var cliRisiko: String?

    var kannCliBeenden: Bool { !(cliRisiko?.istLeer ?? true) }

    /// Gehoert das Update zum Knopf "CLI-kritische Updates" (am Mac und in der Jarvis-Karte)? Vorsichtig gefasst:
    /// neben `cliRisiko` auch jeder Neustart eines Programms, die eigenen Werkzeuge (bauen und starten neu), die
    /// OpenCode-Sitzung (startet eine eigene CLI-Sitzung) und alles aus "Entwicklung …" (tauscht Sprachen, SDKs und
    /// Werkzeuge aus, die laufende Builds und Sitzungen benutzen; die Wirkung ist unklar, also kritisch).
    /// Unabhaengig von der Sicherheitsdringlichkeit.
    var cliKritischGrund: String? {
        if kannCliBeenden { return cliRisiko }
        let a = art.lowercased()
        if a == "reposkript" { return "Baut ein eigenes Werkzeug neu und startet es neu." }
        if a == "opencodesitzung" || a == "kimodelle" || a == "flaschenhals" || a == "uzoptimierer"
            || a == "uzportierer" { return "Startet für das Update eine eigene CLI-Sitzung." }
        if beendenVorUpdate || neuStartenNachUpdate { return "Das Programm wird für das Update beendet und neu gestartet." }
        if gruppe.lowercased().hasPrefix("entwicklung") {
            return "Tauscht einen Teil der Entwicklungsumgebung aus – laufende Builds und Sitzungen können gestört werden."
        }
        return nil
    }

    var istCliKritisch: Bool { cliKritischGrund != nil }

    var akzent: String = "#7C5CFF"

    /// Alle Prozessnamen -- Haupt- und Helferprogramme.
    var alleProzesse: [String] { prozesse + helferProzesse }

    /// True, wenn der Eintrag ein App-Buendel meint statt einer nackten Programmdatei.
    var istAppBuendel: Bool {
        guard let appPfad, !appPfad.isEmpty else { return false }
        return true
    }

    /// Auf Nachfrage aufgeloester Pfad des App-Buendels bzw. der Programmdatei.
    var zielPfad: String {
        if let appPfad, !appPfad.isEmpty { return Pfade.aufloesen(appPfad) }
        return Pfade.aufloesen(exePfadWirksam)
    }

    private var pfadKandidaten: [String] {
        ([exePfad] + exePfadAlternativen).filter { !$0.istLeer }
    }

    /// Der Katalog-Pfad, der auf diesem Rechner existiert -- unaufgeloest, damit die Aufrufer
    /// weiterhin selbst `Pfade.aufloesen` anwenden. Gibt es keinen, bleibt es bei `exePfad`, damit
    /// die Fehlermeldung den erwarteten Ort nennt.
    var exePfadWirksam: String {
        guard !exePfadAlternativen.isEmpty else { return exePfad }
        return pfadKandidaten.first { FileManager.default.fileExists(atPath: Pfade.aufloesen($0)) } ?? exePfad
    }

    /// Gibt es auf diesem Rechner das App-Buendel oder einen der Programmpfade?
    var aufDiesemRechnerVorhanden: Bool {
        if let appPfad, !appPfad.isEmpty, FileManager.default.fileExists(atPath: Pfade.aufloesen(appPfad)) { return true }
        if let vorhandenPfad, !vorhandenPfad.istLeer, FileManager.default.fileExists(atPath: Pfade.aufloesen(vorhandenPfad)) { return true }
        return pfadKandidaten.contains { FileManager.default.fileExists(atPath: Pfade.aufloesen($0)) }
    }

    enum CodingKeys: String, CodingKey {
        case id, name, gruppe, beschreibung, art
        case cask, formel, appPfad, bundleId
        case exePfad, exePfadAlternativen, ausblendenWennFehlt, vorhandenPfad
        case versionsArgumente, updateArgumente, pruefArgumente, npmPaket,
             pruefExitCodes, pruefAbschnitt, pruefZeilenMuster, updateExePfad, versionsUrl, startArgumente
        case pfeilZaehlen, zeitlimitMinuten
        case repoOrdner, skript, skriptArgumente, quellArgument, statusPraefix, projektDatei, dialogWartezeitSekunden
        case prozesse, helferProzesse, beendenVorUpdate, neuStartenNachUpdate
        case hinweis, akzent
        case uebernahmeText, hauptversionNurPerKlick, dauerSchaetzungSekunden, zuletzt, parallel, nach,
             versionsMuster, versionsUrlMuster, versionsDatei, versionsDateiMuster, cliRisiko, ersatzDownload, installExePfad, installArgumente
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        // Jedes Feld einzeln mit Standardwert: ein fehlendes Feld in programs.json darf den
        // gesamten Katalog nicht unlesbar machen (genau das leistet PropertyNameCaseInsensitive
        // plus Standardwerte unter System.Text.Json).
        id = (try? c.decode(String.self, forKey: .id)) ?? ""
        name = (try? c.decode(String.self, forKey: .name)) ?? ""
        gruppe = (try? c.decode(String.self, forKey: .gruppe)) ?? "Weitere"
        beschreibung = (try? c.decode(String.self, forKey: .beschreibung)) ?? ""
        art = (try? c.decode(String.self, forKey: .art)) ?? "brew"
        cask = try? c.decode(String.self, forKey: .cask)
        formel = try? c.decode(String.self, forKey: .formel)
        appPfad = try? c.decode(String.self, forKey: .appPfad)
        bundleId = try? c.decode(String.self, forKey: .bundleId)
        exePfad = (try? c.decode(String.self, forKey: .exePfad)) ?? ""
        exePfadAlternativen = (try? c.decode([String].self, forKey: .exePfadAlternativen)) ?? []
        ausblendenWennFehlt = (try? c.decode(Bool.self, forKey: .ausblendenWennFehlt)) ?? false
        versionsUrl = try? c.decode(String.self, forKey: .versionsUrl)
        versionsArgumente = try? c.decode(String.self, forKey: .versionsArgumente)
        updateArgumente = try? c.decode(String.self, forKey: .updateArgumente)
        pruefArgumente = try? c.decode(String.self, forKey: .pruefArgumente)
        npmPaket = try? c.decode(String.self, forKey: .npmPaket)
        pruefExitCodes = (try? c.decode([Int].self, forKey: .pruefExitCodes)) ?? [0]
        pruefAbschnitt = try? c.decode(String.self, forKey: .pruefAbschnitt)
        pruefZeilenMuster = try? c.decode(String.self, forKey: .pruefZeilenMuster)
        updateExePfad = try? c.decode(String.self, forKey: .updateExePfad)
        startArgumente = try? c.decode(String.self, forKey: .startArgumente)
        pfeilZaehlen = (try? c.decode(Bool.self, forKey: .pfeilZaehlen)) ?? false
        zeitlimitMinuten = (try? c.decode(Int.self, forKey: .zeitlimitMinuten)) ?? 20
        repoOrdner = try? c.decode(String.self, forKey: .repoOrdner)
        skript = try? c.decode(String.self, forKey: .skript)
        skriptArgumente = try? c.decode(String.self, forKey: .skriptArgumente)
        quellArgument = try? c.decode(String.self, forKey: .quellArgument)
        statusPraefix = try? c.decode(String.self, forKey: .statusPraefix)
        projektDatei = try? c.decode(String.self, forKey: .projektDatei)
        dialogWartezeitSekunden = (try? c.decode(Int.self, forKey: .dialogWartezeitSekunden)) ?? 300
        prozesse = (try? c.decode([String].self, forKey: .prozesse)) ?? []
        helferProzesse = (try? c.decode([String].self, forKey: .helferProzesse)) ?? []
        beendenVorUpdate = (try? c.decode(Bool.self, forKey: .beendenVorUpdate)) ?? false
        neuStartenNachUpdate = (try? c.decode(Bool.self, forKey: .neuStartenNachUpdate)) ?? false
        hinweis = try? c.decode(String.self, forKey: .hinweis)
        akzent = (try? c.decode(String.self, forKey: .akzent)) ?? "#7C5CFF"
        vorhandenPfad = try? c.decode(String.self, forKey: .vorhandenPfad)
        uebernahmeText = try? c.decode(String.self, forKey: .uebernahmeText)
        hauptversionNurPerKlick = (try? c.decode(Bool.self, forKey: .hauptversionNurPerKlick)) ?? false
        dauerSchaetzungSekunden = try? c.decode(Int.self, forKey: .dauerSchaetzungSekunden)
        zuletzt = (try? c.decode(Bool.self, forKey: .zuletzt)) ?? false
        parallel = (try? c.decode(Bool.self, forKey: .parallel)) ?? false
        nach = (try? c.decode([String].self, forKey: .nach)) ?? []
        versionsMuster = try? c.decode(String.self, forKey: .versionsMuster)
        versionsUrlMuster = try? c.decode(String.self, forKey: .versionsUrlMuster)
        versionsDatei = try? c.decode(String.self, forKey: .versionsDatei)
        versionsDateiMuster = try? c.decode(String.self, forKey: .versionsDateiMuster)
        cliRisiko = try? c.decode(String.self, forKey: .cliRisiko)
        ersatzDownload = (try? c.decode(Bool.self, forKey: .ersatzDownload)) ?? false
        installExePfad = try? c.decode(String.self, forKey: .installExePfad)
        installArgumente = try? c.decode(String.self, forKey: .installArgumente)
    }
}

struct ProgrammKatalog: Codable {
    var version: Int = 1
    var programme: [ProgrammEintrag] = []

    enum CodingKeys: String, CodingKey { case version, programme }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        version = (try? c.decode(Int.self, forKey: .version)) ?? 1
        programme = (try? c.decode([ProgrammEintrag].self, forKey: .programme)) ?? []
    }

    init() {}
}

// MARK: - Pruefergebnis

enum UpdateZustand {
    case unbekannt
    case pruefe
    case aktuell
    case updateVerfuegbar
    case nichtInstalliert
    case fehler
    case fertig
    case abgebrochen
}

/// Ergebnis einer Pruefung oder eines Update-Laufs.
struct PruefErgebnis {
    var zustand: UpdateZustand
    /// Leer, wenn das Programm nicht installiert ist.
    var installierteVersion: String = ""
    /// Leer, wenn nichts Neueres bekannt ist.
    var verfuegbareVersion: String = ""
    /// Kurze Zeile fuer die Karte; das lange Protokoll geht in den Detailbereich.
    var meldung: String = ""
    var protokoll: String = ""
    /// Der Installer hat das Update abgelegt und schliesst es beim naechsten Start des Programms ab.
    /// Sofort nachzupruefen wuerde die alte Version melden und wie ein Fehlschlag aussehen.
    var erstNachNeustart: Bool = false
    /// Sitzungen, die ohne Einbau endeten (KI-Modelle: fehler, spaeter, uebersprungen). Ein ausstehender Lauf, dessen
    /// Sitzung sich danach so gemeldet hat, ist kein Erfolg (`UpdateKette.stagedUrteil`).
    var ohneEinbau: [OhneEinbau] = []
}

/// Eine Sitzung, die sich ohne Einbau gemeldet hat.
struct OhneEinbau {
    let zeit: Date
    let text: String
    let istFehler: Bool
}

// MARK: - Update-Bericht

enum LaufErgebnis: String, Codable {
    /// Der Fingerabdruck hat sich wie erwartet geaendert -- das Update ist nachweislich angekommen.
    case erfolgreich = "Erfolgreich"
    /// Der Installer hat das Update abgelegt; es wird beim naechsten Start des Programms aktiv.
    case ausstehend = "Ausstehend"
    /// Es war nichts offen, oder der Benutzer hat abgelehnt.
    case abgebrochen = "Abgebrochen"
    /// Das Werkzeug selbst hat einen Fehler gemeldet.
    case fehlgeschlagen = "Fehlgeschlagen"
    /// Der schlimmste Fall und der Grund, warum es diesen Typ gibt: Erfolg gemeldet, aber nichts
    /// hat sich geaendert. Dem Exit-Code blind zu glauben wuerde genau das verstecken.
    case nichtVerifiziert = "NichtVerifiziert"
    /// Nichts war zu installieren: die echte Pruefung (vor oder direkt nach dem Aufruf) hat den
    /// aktuellen Stand bestaetigt.
    case bereitsAktuell = "BereitsAktuell"
}

/// Ein Update-Lauf, geschrieben nach verlauf.jsonl -- damit ein Fehlschlag auch Tage spaeter noch
/// nachvollziehbar ist.
struct UpdateBericht: Codable {
    var zeit: Date = Date()
    var programmId: String = ""
    var name: String = ""
    var art: String = ""

    var ergebnis: LaufErgebnis = .abgebrochen
    var meldung: String = ""

    var versionVorher: String = ""
    var versionNachher: String = ""

    /// Nur bei `ausstehend` gesetzt: die Version, die spaeter erscheinen soll.
    var ausstehendeVersion: String?

    var befehl: String = ""
    var exitCode: Int = 0

    /// Unter Windows: lief der Lauf erhoeht? Auf macOS gibt es keine Rechte-Erhoehung fuer
    /// GUI-Programme; das Feld bleibt fuer die Formatgleichheit der Verlaufsdatei erhalten.
    var erhoeht: Bool = false

    var protokollDatei: String = ""

    /// Wanduhrzeit des ganzen Klicks, Vorpruefung bis Urteil. Nil in Eintraegen vor 1.0.16.
    var dauerSekunden: Double?

    /// Nur die Zeit in den Update-Aufrufen des Anbieters -- ohne Vorpruefung, Beenden-Frage und
    /// Nachpruefung. Treibt die erwartete Dauer.
    var arbeitSekunden: Double?

    /// Wie viele Update-Aufrufe die Kette machte; 0 = nichts installiert.
    var updateAufrufe: Int?

    /// Gesetzt, wenn der Lauf Teil eines Sammellaufs war (siehe sammellaeufe.jsonl).
    var sammelId: String?
    /// Phase im Sammellauf (1 = eigene Werkzeuge, 2 = CLI-kritisch, 3 = Rest, 4 = zum Schluss) und Position.
    var sammelPhase: Int?
    var sammelPosition: Int?

    /// Vom Benutzer abgebrochen und das Programm ist vollstaendig: keine Sitzung von selbst.
    var ohneAutoUebergabe: Bool = false

    var ergebnisText: String {
        switch ergebnis {
        case .erfolgreich: return "Erfolgreich"
        case .ausstehend: return "Ausstehend"
        case .abgebrochen: return "Abgebrochen"
        case .fehlgeschlagen: return "Fehlgeschlagen"
        case .nichtVerifiziert: return "Nicht verifiziert"
        case .bereitsAktuell: return "Bereits aktuell"
        }
    }

    /// Kurze Zeile fuer die Karte: wann, wie es lief, und welche Staende beteiligt waren.
    var kurzfassung: String {
        let versionen: String
        if versionVorher.trimmed.isEmpty && versionNachher.trimmed.isEmpty {
            versionen = ""
        } else if versionVorher == versionNachher || versionNachher.trimmed.isEmpty {
            versionen = "  " + versionVorher
        } else {
            versionen = "  " + versionVorher + " → " + versionNachher
        }
        return "Zuletzt: " + Formate.zeitpunkt(zeit) + " – " + ergebnisText + versionen
    }

    var istFehler: Bool { ergebnis == .fehlgeschlagen || ergebnis == .nichtVerifiziert }

    enum CodingKeys: String, CodingKey {
        case zeit = "Zeit"
        case programmId = "ProgrammId"
        case name = "Name"
        case art = "Art"
        case ergebnis = "Ergebnis"
        case meldung = "Meldung"
        case versionVorher = "VersionVorher"
        case versionNachher = "VersionNachher"
        case ausstehendeVersion = "AusstehendeVersion"
        case befehl = "Befehl"
        case exitCode = "ExitCode"
        case erhoeht = "Erhoeht"
        case protokollDatei = "ProtokollDatei"
        case dauerSekunden = "DauerSekunden"
        case arbeitSekunden = "ArbeitSekunden"
        case updateAufrufe = "UpdateAufrufe"
        case sammelId = "SammelId"
        case sammelPhase = "SammelPhase"
        case sammelPosition = "SammelPosition"
    }

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        zeit = (try? c.decode(Date.self, forKey: .zeit)) ?? Date()
        programmId = (try? c.decode(String.self, forKey: .programmId)) ?? ""
        name = (try? c.decode(String.self, forKey: .name)) ?? ""
        art = (try? c.decode(String.self, forKey: .art)) ?? ""
        ergebnis = (try? c.decode(LaufErgebnis.self, forKey: .ergebnis)) ?? .abgebrochen
        meldung = (try? c.decode(String.self, forKey: .meldung)) ?? ""
        versionVorher = (try? c.decode(String.self, forKey: .versionVorher)) ?? ""
        versionNachher = (try? c.decode(String.self, forKey: .versionNachher)) ?? ""
        ausstehendeVersion = try? c.decode(String.self, forKey: .ausstehendeVersion)
        befehl = (try? c.decode(String.self, forKey: .befehl)) ?? ""
        exitCode = (try? c.decode(Int.self, forKey: .exitCode)) ?? 0
        erhoeht = (try? c.decode(Bool.self, forKey: .erhoeht)) ?? false
        protokollDatei = (try? c.decode(String.self, forKey: .protokollDatei)) ?? ""
        dauerSekunden = try? c.decode(Double.self, forKey: .dauerSekunden)
        arbeitSekunden = try? c.decode(Double.self, forKey: .arbeitSekunden)
        updateAufrufe = try? c.decode(Int.self, forKey: .updateAufrufe)
        sammelId = try? c.decode(String.self, forKey: .sammelId)
        sammelPhase = try? c.decode(Int.self, forKey: .sammelPhase)
        sammelPosition = try? c.decode(Int.self, forKey: .sammelPosition)
    }
}

// MARK: - Kleine Helfer

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var istLeer: Bool { trimmed.isEmpty }
}

enum Formate {
    /// "dd.MM.yyyy, HH:mm" -- dieselbe Schreibweise wie unter Windows.
    static func zeitpunkt(_ datum: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "de_DE")
        f.dateFormat = "dd.MM.yyyy, HH:mm"
        return f.string(from: datum)
    }

    static func datum(_ datum: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "de_DE")
        f.dateFormat = "dd.MM.yyyy"
        return f.string(from: datum)
    }

    static func uhrzeit(_ datum: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f.string(from: datum)
    }

    static func uhrzeitMitSekunden(_ datum: Date) -> String {
        let f = DateFormatter()
        // Feste Ziffern: ClaudeUebergabe erkennt den Zeilenkopf des Protokolls daran.
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "HH:mm:ss"
        return f.string(from: datum)
    }

    static func langerZeitpunkt(_ datum: Date) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "de_DE")
        f.dateFormat = "dd.MM.yyyy, HH:mm:ss"
        return f.string(from: datum)
    }
}
