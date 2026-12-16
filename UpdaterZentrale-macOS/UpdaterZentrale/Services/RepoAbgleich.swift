import Foundation

/// Ergebnis eines Abgleichs. `geholtOk`: git fetch hat geantwortet, origin/main ist frisch.
/// `gezogenOk`: der Checkout steht auf dem Stand von origin (vorgespult oder schon dort).
struct AbgleichErgebnis: Sendable {
    let geholtOk: Bool
    let gezogenOk: Bool
    let meldung: String
    let zeit: Date
}

/// Bringt ~/proggs auf den Stand von origin, bevor die eigenen Werkzeuge geprueft werden: fetch,
/// dann nur Vorspulen -- nie ein Merge, nie ein Rebase, nie ein Stash. Die eigenen Werkzeuge werden
/// aus diesem Checkout gebaut; gegen einen alten Checkout liesse sich nur "es gibt Commits" sagen,
/// nicht welche Version wartet. 1:1-Port von Services/RepoAbgleich.cs.
///
/// Ein Lauf bedient alle Aufrufer: vier Karten, die gleichzeitig pruefen, teilen sich einen einzigen
/// fetch, und ein Ergebnis bleibt zwei Minuten gueltig.
actor RepoAbgleich {
    static let shared = RepoAbgleich()

    private static let gueltig: TimeInterval = 120
    private var lauf: Task<AbgleichErgebnis, Never>?
    private var letztes: AbgleichErgebnis?

    func abgleichen(erzwingen: Bool = false) async -> AbgleichErgebnis {
        if let lauf { return await lauf.value }
        if !erzwingen, let letztes, letztes.geholtOk, Date().timeIntervalSince(letztes.zeit) < Self.gueltig {
            return letztes
        }
        let neu = Task { await Self.ausfuehren(Pfade.repoWurzel) }
        lauf = neu
        let ergebnis = await neu.value
        letztes = ergebnis
        lauf = nil
        return ergebnis
    }

    private static func ausfuehren(_ wurzel: String) async -> AbgleichErgebnis {
        let holen = await Kommandozeile.ausfuehren("/usr/bin/git", ["fetch", "--quiet"],
                                                   zeitlimit: 120, arbeitsverzeichnis: wurzel)
        if holen.abgelaufen || holen.exitCode != 0 {
            return melden(AbgleichErgebnis(geholtOk: false, gezogenOk: false,
                                           meldung: "git fetch fehlgeschlagen (\(holen.abgelaufen ? "Zeitlimit" : "Code \(holen.exitCode)")): "
                                                  + kurz(holen.ausgabe), zeit: Date()))
        }
        // Nur Vorspulen: mit lokalen Aenderungen im Weg oder abweichendem Verlauf verweigert git und
        // aendert nichts. Die Karten zaehlen dann weiter die wartenden Commits.
        // Die unbeaufsichtigte Pruefung wartet nur kurz auf einen fremden Git-Vorgang, das Update laenger.
        let ziehen = await vorspulen(wurzel, nutzerStart: false, fremdWarten: 20)
        if ziehen.abgelaufen || ziehen.exitCode != 0 {
            return melden(AbgleichErgebnis(geholtOk: true, gezogenOk: false,
                                           meldung: "Repo ließ sich nicht vorspulen (\(vorspulGrund(ziehen))): "
                                                  + kurz(ziehen.ausgabe), zeit: Date()))
        }
        return melden(AbgleichErgebnis(geholtOk: true, gezogenOk: true,
                                       meldung: "Repo ist auf dem Stand von origin.", zeit: Date()))
    }

    /// Ein grosser Rueckstand schreibt tausende Dateien und laedt LFS-Dateien. Ein kurzes Limit
    /// wuergte genau diesen Lauf ab und hinterliesse den halben Zustand, den die Schritte unten reparieren.
    static let vorspulZeitlimit: TimeInterval = 15 * 60

    /// Eine juengere Sperre kann einem gerade startenden git gehoeren.
    static let sperreMindestalter: TimeInterval = 120

    /// Spult auf den Upstream vor. Eine verwaiste index.lock wird immer entfernt. Was den Index anfasst
    /// oder lokale Aenderungen beiseitelegt, laeuft nur bei einem vom Nutzer gestarteten Update: Die
    /// Pruefung davor laeuft auch unbeaufsichtigt, waehrend parallele Sitzungen Dateien vorgemerkt haben.
    /// `nutzerStart`: Erst ein abgebrochenes Vorspulen vollenden, dann erst der Autostash; umgekehrt
    /// staesche er tausende Scheinaenderungen. 1:1-Port von RepoAbgleich.VorspulenAsync.
    static func vorspulen(_ wurzel: String, nutzerStart: Bool,
                          protokoll: Fortschritt? = nil,
                          fremdWarten: TimeInterval = RepoAbgleich.fremdWartezeit) async -> BefehlErgebnis {
        await sperreFreimachen(wurzel, protokoll)

        // Eine andere Sitzung kann mitten in ihrem eigenen stash → pull --rebase → pop stehen: HEAD ist
        // bis dahin losgeloest, ein merge scheitert mit "HEAD does not point to a branch", oder der
        // Autostash unten liefe auf ihren halben Stand (Windows 12.12.2026). Abwarten, sonst nichts anfassen.
        if let fremd = await fremdenVorgangAbwarten(wurzel, fremdWarten, protokoll) { return fremd }
        // Ungeloeste Konflikte (z. B. ein kollidiertes fremdes stash pop) sind offene Arbeit von jemandem.
        if let offen = await offeneKonflikte(wurzel) { return offen }

        let git = "/usr/bin/git"
        var zug = await Kommandozeile.ausfuehren(git, ["merge", "--ff-only", "--quiet", "@{u}"],
                                                 zeitlimit: vorspulZeitlimit, arbeitsverzeichnis: wurzel)
        // Wettlauf mit einem fremden Vorgang, der erst nach der Pruefung oben begann: abwarten, einmal neu.
        if zug.exitCode != 0, !zug.abgelaufen, meldetLosgeloestenHead(zug.ausgabe) {
            if let fremd = await fremdenVorgangAbwarten(wurzel, fremdWarten, protokoll) { return fremd }
            if let offen = await offeneKonflikte(wurzel) { return offen }
            // Sein letzter Schritt (stash pop) kann die Sperre noch halten, auch wenn er vor der Pruefung endete.
            await sperreFreimachen(wurzel, protokoll)
            zug = await Kommandozeile.ausfuehren(git, ["merge", "--ff-only", "--quiet", "@{u}"],
                                                 zeitlimit: vorspulZeitlimit, arbeitsverzeichnis: wurzel)
        }
        if zug.exitCode == 0 || zug.abgelaufen || !nutzerStart
            || zug.ausgabe.localizedCaseInsensitiveContains("index.lock")
            || meldetLosgeloestenHead(zug.ausgabe) {
            return zug
        }

        if let repariert = await halbesVorspulenVollenden(wurzel, protokoll) { return repariert }

        // Ein kollidierender Autostash hinterlaesst Konfliktmarker in fremder, unfertiger Arbeit und parkt
        // sie im Stash (Windows 12.12.2026): vorher vorhersagen und dann nichts anfassen. Kollidiert nur
        // die Frontmatter-Zeile "modified:" einer Notiz (Claude-Gedaechtnis, Windows 15.12.2026), wird nur
        // sie an HEAD angeglichen; bleibt danach ein echter Konflikt, bekommt die Datei ihre Bytes zurueck.
        var kollidiert = await ueberschneidung(wurzel) ?? []
        if !kollidiert.isEmpty {
            let angeglichen = await stempelAngleichen(wurzel, kollidiert)
            if !angeglichen.isEmpty {
                // nil = git kann es nicht sagen (Sperre, Zeitlimit): kein Beweis, gilt als Konflikt.
                let nochmal = await ueberschneidung(wurzel)
                if nochmal?.isEmpty != true {
                    stempelZuruecksetzen(wurzel, angeglichen)
                    if let nochmal { kollidiert = nochmal }
                } else {
                    kollidiert = []
                    berichten(protokoll, "repo.stempel", "Nur die Zeitstempel-Zeile „modified:“ kollidierte ("
                              + angeglichen.map(\.pfad).joined(separator: ", ")
                              + "): an den Stand von HEAD angeglichen, der übrige lokale Inhalt bleibt.")
                }
            }
            if !kollidiert.isEmpty {
                return BefehlErgebnis(exitCode: 1, ausgabe: ueberschneidungText + kollidiert.prefix(5).joined(separator: ", ")
                                      + (kollidiert.count > 5 ? " …" : "") + " – nichts vorgespult, nichts gestasht.",
                                      abgelaufen: false)
            }
        }

        // Der oberste Stash vor dem Lauf: verworfen wird spaeter nur ein Eintrag, den DIESER Merge angelegt hat,
        // nie der Autostash eines frueheren Laufs oder einer parallelen Sitzung (`pull --rebase --autostash`).
        let stashVorher = await obersterStash(wurzel)
        let mitStash = await Kommandozeile.ausfuehren(git, ["merge", "--ff-only", "--quiet", "--autostash", "@{u}"],
                                                      zeitlimit: vorspulZeitlimit, arbeitsverzeichnis: wurzel)
        // git meldet hier Erfolg: Der Baum steht auf dem Upstream, die lokalen Aenderungen warten im Stash.
        // Entschieden an den ungemergten Dateien, nicht nur am Wortlaut: git 2.56 sagt "applying them resulted
        // in conflicts" statt "safe in the stash" (Windows 1.3.125/1.3.127).
        let konflikt: Bool
        if mitStash.exitCode == 0 {
            if meldetStashKonflikt(mitStash.ausgabe) {
                konflikt = true
            } else {
                konflikt = !(await konfliktDateien(wurzel)).isEmpty
            }
        } else {
            konflikt = false
        }
        if konflikt {
            // Kollidierten nur Laufzeitdateien und sind sie aufgeloest, ist der Stash vollstaendig angewendet:
            // dann ist das Vorspulen gelungen, und der Stash-Eintrag waere nur noch eine doppelte Kopie.
            if await laufzeitdateienEntkonflikten(wurzel, protokoll) {
                // Ein kollidiertes Anwenden laesst die sauber gemergten Pfade vorgemerkt; ein sauberer Autostash
                // nicht. Sonst nimmt ein `git commit` ohne Pfade einer parallelen Sitzung sie mit -- deshalb
                // immer, sobald kein Konflikt mehr offen ist, auch wenn der Stash danach liegen bleibt.
                let ausIndex = await Kommandozeile.ausfuehren(git, ["reset", "--quiet"],
                                                              zeitlimit: 120, arbeitsverzeichnis: wurzel)
                // Verworfen nur, wenn oben ein neuer Autostash liegt -- sonst haelt der Eintrag vielleicht die
                // einzige Kopie der lokalen Arbeit oder ist ein aelterer Stash von jemand anderem.
                if ausIndex.exitCode == 0, !ausIndex.abgelaufen, await autostashOben(wurzel),
                   let jetzt = await obersterStash(wurzel), jetzt != stashVorher {
                    _ = await Kommandozeile.ausfuehren(git, ["stash", "drop", "--quiet", "stash@{0}"],
                                                       zeitlimit: 120, arbeitsverzeichnis: wurzel)
                    berichten(protokoll, "repo.laufzeitdatei", "Nur Laufzeitdateien kollidierten, der Autostash ist vollständig übernommen.")
                    return BefehlErgebnis(exitCode: 0, ausgabe: mitStash.ausgabe, abgelaufen: false)
                }
            }
            // Erkannt allein an den ungemergten Dateien (anderer Wortlaut, --quiet): das Merkmal vorn, damit
            // vorspulGrund "liegen jetzt im Git-Stash" meldet statt "abweichender Verlauf".
            let ausgabe = meldetStashKonflikt(mitStash.ausgabe) ? mitStash.ausgabe
                : "Autostash: applying them resulted in conflicts.\n" + mitStash.ausgabe
            return BefehlErgebnis(exitCode: 1, ausgabe: ausgabe, abgelaufen: false)
        }
        return mitStash
    }

    /// git bis 2.55: "safe in the stash"; git 2.56: "applying them resulted in conflicts" (Windows 12.12.2026).
    private static let stashKonflikte = ["safe in the stash", "resulted in conflicts"]

    static func meldetStashKonflikt(_ ausgabe: String) -> Bool {
        stashKonflikte.contains { merkmal in ausgabe.localizedCaseInsensitiveContains(merkmal) }
    }

    static let ueberschneidungText = "Lokale Änderungen stehen im Konflikt mit den neuen Commits: "

    /// Dateien, in denen die lokalen Aenderungen auf den neuen Commits wirklich kollidieren wuerden,
    /// ohne Laufzeitdateien: der Dreiwege-Merge des Autostashs, vorhergesagt ohne Arbeitsbaum oder
    /// Stash-Liste anzufassen (`git stash create` + `git merge-tree`). Leer, wenn nichts kollidiert; nil,
    /// wenn git es nicht sagen kann (Sperre, Zeitlimit, aeltere git-Fassung ohne --merge-base): dann
    /// entscheidet der Autostash. 1:1-Port von RepoAbgleich.UeberschneidungAsync.
    private static func ueberschneidung(_ wurzel: String) async -> [String]? {
        let git = "/usr/bin/git"
        let stash = await Kommandozeile.ausfuehren(git, ["stash", "create"], zeitlimit: 120, arbeitsverzeichnis: wurzel)
        guard stash.exitCode == 0, !stash.abgelaufen else { return nil }
        guard let lokal = gitZeilen(stash.ausgabe).first(where: istObjektId) else { return [] }
        // Unmaskierte Pfade: eine Notiz unter einem Ordner mit Umlaut muss auf der Platte gefunden werden.
        let probe = await Kommandozeile.ausfuehren(git, ["-c", "core.quotePath=false", "merge-tree", "--write-tree",
                                                         "--name-only", "--no-messages", "--merge-base=HEAD", lokal, "@{u}"],
                                                   zeitlimit: 120, arbeitsverzeichnis: wurzel)
        if probe.exitCode == 0, !probe.abgelaufen { return [] }
        guard probe.exitCode == 1, !probe.abgelaufen else { return nil }
        var gesehen = Set<String>()
        return gitZeilen(probe.ausgabe).filter { zeile in
            !istObjektId(zeile) && !laufzeitdateien.contains(zeile) && gesehen.insert(zeile).inserted
        }
    }

    /// Die Zeilen einer git-Antwort ohne git-eigene Hinweise (warning/hint/error/fatal).
    private static func gitZeilen(_ text: String) -> [String] {
        let hinweise = ["warning:", "hint:", "error:", "fatal:"]
        return text.split(separator: "\n")
            .map { teil in teil.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { zeile in !zeile.isEmpty && !hinweise.contains { hinweis in zeile.lowercased().hasPrefix(hinweis) } }
    }

    /// Die ungemergten Pfade; leer, wenn es keine gibt oder git es nicht sagen kann.
    private static func konfliktDateien(_ wurzel: String) async -> [String] {
        let offen = await Kommandozeile.ausfuehren("/usr/bin/git", ["-c", "core.quotePath=false", "diff", "--name-only", "--diff-filter=U"],
                                                   zeitlimit: 120, arbeitsverzeichnis: wurzel)
        return offen.exitCode == 0 && !offen.abgelaufen ? gitZeilen(offen.ausgabe) : []
    }

    /// Die Objekt-Id des obersten Stash-Eintrags; nil, wenn es keinen gibt oder git nicht antwortet.
    private static func obersterStash(_ wurzel: String) async -> String? {
        let lauf = await Kommandozeile.ausfuehren("/usr/bin/git", ["rev-parse", "-q", "--verify", "refs/stash"],
                                                  zeitlimit: 120, arbeitsverzeichnis: wurzel)
        guard lauf.exitCode == 0, !lauf.abgelaufen else { return nil }
        return gitZeilen(lauf.ausgabe).first(where: istObjektId)
    }

    /// Ob der oberste Stash-Eintrag der Autostash von `merge --autostash` ist.
    private static func autostashOben(_ wurzel: String) async -> Bool {
        let oben = await Kommandozeile.ausfuehren("/usr/bin/git", ["stash", "list", "-1", "--format=%gs"],
                                                  zeitlimit: 120, arbeitsverzeichnis: wurzel)
        guard oben.exitCode == 0, !oben.abgelaufen, let eintrag = gitZeilen(oben.ausgabe).first else { return false }
        return eintrag.localizedCaseInsensitiveContains("autostash")
    }

    private static func istObjektId(_ zeile: String) -> Bool {
        (zeile.count == 40 || zeile.count == 64) && zeile.allSatisfy { zeichen in "0123456789abcdef".contains(zeichen) }
    }

    /// Die erste "modified:"-Zeile eines fuehrenden YAML-Frontmatters, ohne Zeilenumbruch.
    private static let stempelMuster = try! NSRegularExpression(
        pattern: #"\A---\r?\n(?:(?!---\r?\n)[^\r\n]*\r?\n)*?([ \t]*modified:[^\r\n]*)"#)

    private static func stempelZeile(_ text: String) -> Range<String.Index>? {
        guard let treffer = stempelMuster.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)) else { return nil }
        return Range(treffer.range(at: 1), in: text)
    }

    private static let stempelAllein = try! NSRegularExpression(pattern: #"^[ \t]*modified:[^\r\n]*$"#)

    private static func istStempelZeile(_ zeile: String) -> Bool {
        stempelAllein.firstMatch(in: zeile, range: NSRange(zeile.startIndex..., in: zeile)) != nil
    }

    /// Der lokale Text mit `headZeile` als "modified:"-Zeile; nil, wenn der Text keine hat, die Zeile
    /// keine Stempelzeile ist oder beide gleich sind. Sonst aendert sich nichts.
    static func stempelAngleichen(lokal: String, headZeile: String) -> String? {
        let ziel = headZeile.trimmingCharacters(in: CharacterSet(charactersIn: "\r\n"))
        guard let l = stempelZeile(lokal), istStempelZeile(ziel), String(lokal[l]) != ziel else { return nil }
        return lokal.replacingCharacters(in: l, with: ziel)
    }

    private struct Angeglichen { let pfad: String; let vorher: Data; let nachher: Data }

    private static func stempelAngleichen(_ wurzel: String, _ kollidiert: [String]) async -> [Angeglichen] {
        var ergebnis: [Angeglichen] = []
        for pfad in kollidiert where pfad.lowercased().hasSuffix(".md") {
            let url = URL(fileURLWithPath: wurzel).appendingPathComponent(pfad)
            // Nur die Stempelzeile von HEAD, nicht die ganze Notiz: jede Befehlsausgabe landet in der Diagnose.
            let head = await Kommandozeile.ausfuehren("/usr/bin/git",
                                                      ["-c", "core.quotePath=false", "grep", "-h", "-m", "1", "-E",
                                                       "^[[:blank:]]*modified:", "HEAD", "--", pfad],
                                                      zeitlimit: 60, arbeitsverzeichnis: wurzel)
            guard head.exitCode == 0, !head.abgelaufen,
                  let headZeile = head.ausgabe.components(separatedBy: "\n")
                      .map({ zeile in zeile.trimmingCharacters(in: CharacterSet(charactersIn: "\r")) })
                      .first(where: istStempelZeile) else { continue }
            // Lesen, aendern, schreiben in einem kurzen Schritt: dazwischen laeuft nichts Langsames.
            guard let vorher = try? Data(contentsOf: url) else { continue }
            let bom = vorher.starts(with: [0xEF, 0xBB, 0xBF]) ? 3 : 0
            guard let text = String(data: vorher.dropFirst(bom), encoding: .utf8),
                  let neu = stempelAngleichen(lokal: text, headZeile: headZeile) else { continue }
            let nachher = vorher.prefix(bom) + Data(neu.utf8)
            guard (try? nachher.write(to: url)) != nil else { continue }
            ergebnis.append(Angeglichen(pfad: pfad, vorher: vorher, nachher: nachher))
        }
        return ergebnis
    }

    /// Gibt den Dateien ihre genauen Bytes zurueck, ausser jemand hat sie inzwischen geschrieben.
    private static func stempelZuruecksetzen(_ wurzel: String, _ angeglichen: [Angeglichen]) {
        for eintrag in angeglichen {
            let url = URL(fileURLWithPath: wurzel).appendingPathComponent(eintrag.pfad)
            if (try? Data(contentsOf: url)) == eintrag.nachher { try? eintrag.vorher.write(to: url) }
        }
    }

    static let fremderVorgang = "Ein anderer Git-Vorgang läuft noch im Repo: "
    static let offeneKonflikteText = "Im Arbeitsbaum stehen ungelöste Konflikte: "
    /// stash → pull --rebase → pop einer CLI-Sitzung dauert Sekunden, ein grosser Rueckstand ein, zwei Minuten.
    static let fremdWartezeit: TimeInterval = 3 * 60

    static func meldetLosgeloestenHead(_ ausgabe: String) -> Bool {
        ausgabe.localizedCaseInsensitiveContains("does not point to a branch")
    }

    /// Welcher Git-Vorgang halb fertig im Checkout steht, direkt aus dem Git-Ordner gelesen (kein git-Aufruf,
    /// keine Sperre): Rebase/am, Merge, Cherry-Pick, Revert oder losgeloester HEAD. nil, wenn keiner.
    /// 1:1-Port von RepoAbgleich.LaufenderGitVorgang (Windows 1.3.140).
    static func laufenderGitVorgang(_ gitOrdner: String) -> String? {
        let fm = FileManager.default
        func da(_ name: String) -> Bool { fm.fileExists(atPath: (gitOrdner as NSString).appendingPathComponent(name)) }
        if da("rebase-merge") || da("rebase-apply") { return "Rebase" }
        if da("MERGE_HEAD") { return "Merge" }
        if da("CHERRY_PICK_HEAD") { return "Cherry-Pick" }
        if da("REVERT_HEAD") { return "Revert" }
        let head = (gitOrdner as NSString).appendingPathComponent("HEAD")
        guard fm.fileExists(atPath: head) else { return nil }
        guard let inhalt = try? String(contentsOfFile: head, encoding: .utf8) else { return "HEAD wird gerade geschrieben" }
        return inhalt.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("ref:")
            ? nil : losgeloest
    }

    static let losgeloest = "losgelöster HEAD (kein Branch ausgecheckt)"
    /// Ein losgeloester HEAD ohne Vorgangsmarke kann auch Absicht sein (Tag, bisect). Er gilt nur als laufender
    /// Vorgang, solange sich etwas bewegt (HEAD aendert sich, index.lock besteht); so lange ruhig: sofort verweigern.
    static let losgeloestRuhe: TimeInterval = 8

    private static func dauer(_ zeit: TimeInterval) -> String {
        zeit < 60 ? "\(Int(zeit.rounded(.up))) s" : "\(Int((zeit / 60).rounded(.up))) min"
    }

    /// Letzte Aenderung von HEAD und ob index.lock besteht: das bewegt sich, solange ein git laeuft.
    private static func bewegung(_ gitOrdner: String) -> (head: Date?, sperre: Bool) {
        let fm = FileManager.default
        let head = (try? fm.attributesOfItem(atPath: (gitOrdner as NSString).appendingPathComponent("HEAD")))?[.modificationDate] as? Date
        return (head, fm.fileExists(atPath: (gitOrdner as NSString).appendingPathComponent("index.lock")))
    }

    /// Wartet, solange ein anderer Git-Vorgang halb fertig im Checkout steht. nil, wenn keiner (mehr);
    /// sonst eine Verweigerung, die nichts anfasst.
    private static func fremdenVorgangAbwarten(_ wurzel: String, _ warten: TimeInterval,
                                               _ protokoll: Fortschritt?) async -> BefehlErgebnis? {
        var gitOrdner = (wurzel as NSString).appendingPathComponent(".git")
        var istOrdner: ObjCBool = false
        if !FileManager.default.fileExists(atPath: gitOrdner, isDirectory: &istOrdner) || !istOrdner.boolValue {
            let frage = await Kommandozeile.ausfuehren("/usr/bin/git", ["rev-parse", "--absolute-git-dir"],
                                                       zeitlimit: 60, arbeitsverzeichnis: wurzel)
            let pfad = frage.ausgabe.split(separator: "\n").map { $0.trimmingCharacters(in: .whitespaces) }
                .first { $0.hasPrefix("/") } ?? ""
            guard frage.exitCode == 0, !pfad.isEmpty else { return nil }
            gitOrdner = pfad
        }
        guard var vorgang = laufenderGitVorgang(gitOrdner) else { return nil }
        berichten(protokoll, "repo.fremder-vorgang",
                  fremderVorgang + vorgang + " – warte bis zu \(dauer(warten)), bis er fertig ist.")
        let bis = Date().addingTimeInterval(warten)
        var zuletzt = bewegung(gitOrdner)
        var ruhigSeit = zuletzt.sperre ? Date.distantFuture : Date()
        while Date() < bis {
            // Abbruch beendet das Warten sofort: try? schluckte den CancellationError, die Schleife liefe heiss.
            do { try await Task.sleep(nanoseconds: 2_000_000_000) } catch {
                return BefehlErgebnis(exitCode: 1, ausgabe: fremderVorgang + vorgang + " – abgebrochen.", abgelaufen: false)
            }
            guard let noch = laufenderGitVorgang(gitOrdner) else {
                // Sein letzter Schritt (stash pop) kann die Sperre noch einen Moment halten.
                await sperreFreimachen(wurzel, protokoll)
                return nil
            }
            vorgang = noch
            let jetzt = bewegung(gitOrdner)
            if jetzt.sperre || jetzt.head != zuletzt.head { ruhigSeit = Date() }
            zuletzt = jetzt
            if vorgang == losgeloest, Date().timeIntervalSince(ruhigSeit) >= losgeloestRuhe {
                return BefehlErgebnis(exitCode: 1, ausgabe: fremderVorgang + losgeloest
                                      + ", ohne laufenden Rebase oder Merge – ein Branch muss ausgecheckt sein, nichts vorgespult, nichts gestasht.",
                                      abgelaufen: false)
            }
        }
        return BefehlErgebnis(exitCode: 1, ausgabe: fremderVorgang + vorgang
                              + " – nach \(dauer(warten)) nicht beendet, nichts vorgespult, nichts gestasht.",
                              abgelaufen: false)
    }

    /// Verweigerung bei ungeloesten Konflikten im Arbeitsbaum; nil, wenn keine offen sind oder git nicht antwortet.
    private static func offeneKonflikte(_ wurzel: String) async -> BefehlErgebnis? {
        let dateien = Array(Set(await konfliktDateien(wurzel))).sorted()
        guard !dateien.isEmpty else { return nil }
        return BefehlErgebnis(exitCode: 1, ausgabe: offeneKonflikteText + dateien.prefix(5).joined(separator: ", ")
                              + (dateien.count > 5 ? " …" : "") + " – nichts vorgespult, nichts gestasht.",
                              abgelaufen: false)
    }

    /// Dateien, die der OpenLauncher zur Laufzeit neu schreibt (models.json) und die zugleich versioniert
    /// sind. Kollidiert der Autostash mit ihnen, bleiben Konfliktmarker stehen; der Launcher kann das
    /// nicht lesen, faellt auf seine Vorgaben zurueck und ueberschreibt die Modell-Liste des Nutzers.
    /// 1:1-Port von RepoAbgleich.Laufzeitdateien (Windows 1.3.80).
    /// Voller Pfad relativ zur Repo-Wurzel: eine gleichnamige Datei eines anderen Projekts bleibt unberuehrt.
    private static let laufzeitdateien: Set<String> = ["OpenLauncher/models.json"]

    /// Nach einem kollidierenden Autostash gewinnt bei Laufzeitdateien der eigene Stand: die Stash-Seite
    /// ("theirs" beim Anwenden eines Stashs) nehmen und aus dem Index nehmen. Andere Konfliktdateien
    /// behalten ihre Marker, der Stash bleibt liegen.
    /// - Returns: true, wenn danach kein Konflikt mehr offen ist (alle waren Laufzeitdateien).
    private static func laufzeitdateienEntkonflikten(_ wurzel: String, _ protokoll: Fortschritt?) async -> Bool {
        let git = "/usr/bin/git"
        let offen = await konfliktDateien(wurzel)
        // Nichts aufgeloest ist kein Beweis, dass der Stash angewendet wurde (git behaelt ihn nach einem
        // gescheiterten Anwenden): dann bleibt er liegen (Windows 1.3.127).
        guard !offen.isEmpty else { return false }
        var alleGeloest = true
        for zeile in Set(offen) {
            guard laufzeitdateien.contains(zeile) else { alleGeloest = false; continue }
            let lokal = await Kommandozeile.ausfuehren(git, ["checkout", "--theirs", "--", zeile],
                                                       zeitlimit: 120, arbeitsverzeichnis: wurzel)
            guard lokal.exitCode == 0 else { alleGeloest = false; continue }
            _ = await Kommandozeile.ausfuehren(git, ["reset", "--quiet", "--", zeile],
                                               zeitlimit: 120, arbeitsverzeichnis: wurzel)
            berichten(protokoll, "repo.laufzeitdatei", "\(zeile): Konflikt mit dem Autostash, der lokale Stand bleibt erhalten.")
        }
        return alleGeloest
    }

    /// Der echte Grund einer Verweigerung, nicht die uebliche Vermutung.
    static func vorspulGrund(_ lauf: BefehlErgebnis) -> String {
        if lauf.abgelaufen { return "Zeitlimit überschritten" }
        if lauf.ausgabe.hasPrefix(fremderVorgang) || meldetLosgeloestenHead(lauf.ausgabe) {
            return "ein anderer Git-Vorgang (Rebase, Merge, Stash einer anderen Sitzung) lief gleichzeitig im Repo – nichts angefasst, später erneut versuchen"
        }
        if lauf.ausgabe.hasPrefix(offeneKonflikteText) {
            return "im Arbeitsbaum stehen ungelöste Konflikte einer anderen Sitzung – erst auflösen, nichts angefasst"
        }
        if lauf.ausgabe.hasPrefix(ueberschneidungText) {
            return "lokale Änderungen stehen im Konflikt mit den neuen Commits – nichts angefasst"
        }
        if meldetStashKonflikt(lauf.ausgabe) {
            return "lokale Änderungen kollidieren mit den neuen Commits, sie liegen jetzt im Git-Stash"
        }
        return lauf.ausgabe.localizedCaseInsensitiveContains("index.lock")
            ? "Git-Sperre .git/index.lock: ein anderer Git-Prozess läuft, oder ein abgebrochener hat sie hinterlassen"
            : "lokale Änderungen oder abweichender Verlauf"
    }

    static func sperreVerwaist(sperreZeit: Date, jetzt: Date, gitLaeuft: Bool) -> Bool {
        !gitLaeuft && jetzt.timeIntervalSince(sperreZeit) >= sperreMindestalter
    }

    private static func sperreFreimachen(_ wurzel: String, _ protokoll: Fortschritt?) async {
        let sperre = (wurzel as NSString).appendingPathComponent(".git/index.lock")
        let bis = Date().addingTimeInterval(60)
        while let attribute = try? FileManager.default.attributesOfItem(atPath: sperre) {
            let zeit = attribute[.modificationDate] as? Date ?? Date()
            let suche = await Kommandozeile.ausfuehren("/usr/bin/pgrep", ["-x", "git"], zeitlimit: 10)
            // pgrep antwortet 0 bei Treffern und 1 ohne; alles andere heisst: unbekannt, also nichts loeschen.
            if suche.exitCode == 1, sperreVerwaist(sperreZeit: zeit, jetzt: Date(), gitLaeuft: false) {
                guard (try? FileManager.default.removeItem(atPath: sperre)) != nil else { return }
                berichten(protokoll, "repo.sperre", "Verwaiste Git-Sperre .git/index.lock entfernt.")
                return
            }
            if Date() >= bis { return }
            try? await Task.sleep(nanoseconds: 3_000_000_000)
        }
    }

    /// Darunter laesst sich ein abgebrochener Lauf nicht von normaler lokaler Arbeit trennen; der Autostash reicht.
    private static let halbMindestens = 10

    /// git schreibt erst die Dateien und setzt HEAD zuletzt. Ein dazwischen abgebrochener Lauf hinterlaesst
    /// Dateien, die zum Upstream passen und von HEAD abweichen; von Hand entstehen die nicht in dieser Zahl.
    /// `geschrieben`: weicht von HEAD ab, passt zum Upstream. `eigeneArbeit`: weicht von beiden ab.
    static func istHalbesVorspulen(geschrieben: Int, eigeneArbeit: Int) -> Bool {
        geschrieben >= halbMindestens && geschrieben > eigeneArbeit
    }

    /// Vollendet ein abgebrochenes Vorspulen, egal wo es starb. Jede Datei zaehlt nach ihrem Inhalt: Gleicht
    /// sie noch HEAD, wurde sie nur nicht mehr geschrieben und kommt aus dem Upstream; weicht sie von beiden
    /// ab, ist sie lokale Arbeit und bleibt. HEAD wandert zuletzt, ein Fehler unterwegs hinterlaesst also den
    /// Zustand, in dem der naechste Lauf es erneut versucht. nil: kein abgebrochenes Vorspulen.
    private static func halbesVorspulenVollenden(_ wurzel: String, _ protokoll: Fortschritt?) async -> BefehlErgebnis? {
        let git = "/usr/bin/git"
        let limit: TimeInterval = 300
        let vorfahr = await Kommandozeile.ausfuehren(git, ["merge-base", "--is-ancestor", "HEAD", "@{u}"],
                                                     zeitlimit: limit, arbeitsverzeichnis: wurzel)
        if vorfahr.exitCode != 0 { return nil }

        // Vorgemerktes gehoert einer parallelen Sitzung, ein Reset naehme es aus dem Index.
        let vorgemerkt = await Kommandozeile.ausfuehren(git, ["diff", "--cached", "--quiet"],
                                                        zeitlimit: limit, arbeitsverzeichnis: wurzel)
        if vorgemerkt.exitCode != 0 { return nil }

        let nurPfade = ["-c", "core.quotePath=false", "diff", "--name-only"]
        let zuHead = await Kommandozeile.ausfuehren(git, nurPfade, zeitlimit: limit, arbeitsverzeichnis: wurzel)
        if zuHead.exitCode != 0 { return nil }
        let geaendert = pfade(zuHead.ausgabe)
        if geaendert.count < halbMindestens { return nil }

        // Ein eigener Index vergleicht den Arbeitsbaum mit dem Upstream, ohne den echten anzufassen.
        let tempIndex = (NSTemporaryDirectory() as NSString).appendingPathComponent("updaterzentrale-index-\(UUID().uuidString)")
        defer {
            try? FileManager.default.removeItem(atPath: tempIndex)
            try? FileManager.default.removeItem(atPath: tempIndex + ".lock")
        }
        let umgebung = ["GIT_INDEX_FILE": tempIndex]
        let lesen = await Kommandozeile.ausfuehren(git, ["read-tree", "@{u}"], zeitlimit: limit,
                                                   arbeitsverzeichnis: wurzel, zusatzUmgebung: umgebung)
        if lesen.exitCode != 0 { return nil }
        let vergleich = await Kommandozeile.ausfuehren(git, nurPfade, zeitlimit: limit,
                                                       arbeitsverzeichnis: wurzel, zusatzUmgebung: umgebung)
        if vergleich.exitCode != 0 { return nil }
        let zuUpstream = pfade(vergleich.ausgabe)

        let eigeneArbeit = geaendert.intersection(zuUpstream).count
        guard istHalbesVorspulen(geschrieben: geaendert.count - eigeneArbeit, eigeneArbeit: eigeneArbeit) else { return nil }

        func vollerPfad(_ pfad: String) -> String { (wurzel as NSString).appendingPathComponent(pfad) }
        let nachholen = zuUpstream.filter {
            !geaendert.contains($0) || !FileManager.default.fileExists(atPath: vollerPfad($0))
        }
        if !nachholen.isEmpty {
            let liste = (NSTemporaryDirectory() as NSString).appendingPathComponent("updaterzentrale-pfade-\(UUID().uuidString)")
            defer { try? FileManager.default.removeItem(atPath: liste) }
            do {
                try nachholen.joined(separator: "\n").write(toFile: liste, atomically: true, encoding: .utf8)
            } catch {
                return BefehlErgebnis(exitCode: 1, ausgabe: "Pfadliste nicht schreibbar: \(error.localizedDescription)", abgelaufen: false)
            }
            let holen = await Kommandozeile.ausfuehren(git, ["checkout", "@{u}", "--pathspec-from-file=\(liste)"],
                                                       zeitlimit: vorspulZeitlimit, arbeitsverzeichnis: wurzel)
            if holen.exitCode != 0 { return holen }
        }

        // Upstream entfernt, hier unberuehrt: Der abgebrochene Lauf kam nur nicht mehr dazu.
        let entfernt = await Kommandozeile.ausfuehren(git, ["-c", "core.quotePath=false", "diff", "--name-only", "--diff-filter=D", "HEAD", "@{u}"],
                                                      zeitlimit: limit, arbeitsverzeichnis: wurzel)
        if entfernt.exitCode == 0 {
            for pfad in pfade(entfernt.ausgabe).subtracting(geaendert) {
                try? FileManager.default.removeItem(atPath: vollerPfad(pfad))
            }
        }

        let zurueck = await Kommandozeile.ausfuehren(git, ["reset", "-q", "--mixed", "@{u}"],
                                                     zeitlimit: vorspulZeitlimit, arbeitsverzeichnis: wurzel)
        if zurueck.exitCode != 0 { return zurueck }

        let meldung = "Abgebrochenes Vorspulen vollendet: HEAD und Index auf den Stand von origin gesetzt, "
                    + "\(nachholen.count) Datei(en) nachgeholt, \(eigeneArbeit) lokale Änderung(en) behalten."
        berichten(protokoll, "repo.halbes-vorspulen", meldung)
        return BefehlErgebnis(exitCode: 0, ausgabe: meldung, abgelaufen: false)
    }

    /// Die Ausgabe enthaelt auch stderr; nur Zeilen, die keine Meldung von git sein koennen, sind Pfade.
    private static func pfade(_ text: String) -> Set<String> {
        Set(text.split(separator: "\n")
            .map { $0.trimmingCharacters(in: CharacterSet(charactersIn: "\r\" \t")) }
            .filter { !$0.isEmpty && !$0.hasPrefix("warning: ") && !$0.hasPrefix("hint: ") })
    }

    private static func berichten(_ protokoll: Fortschritt?, _ typ: String, _ meldung: String) {
        protokoll?.berichte(meldung)
        Diagnose.ereignis(.warnung, "repo", typ, meldung)
    }

    private static func melden(_ ergebnis: AbgleichErgebnis) -> AbgleichErgebnis {
        Diagnose.ereignis(ergebnis.gezogenOk ? .info : .warnung, "repo", "repo.abgleich", ergebnis.meldung)
        return ergebnis
    }

    private static func kurz(_ text: String) -> String {
        let zeile = text.replacingOccurrences(of: "\n", with: " ").trimmed
        return zeile.count > 300 ? String(zeile.prefix(300)) + " …" : zeile
    }
}
