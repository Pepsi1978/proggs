import Foundation

/// Das Repo liegt am Mac: Jarvis liest es direkt und fragt für größere Prüfungen das CLI im Hintergrund, ohne die Grenzen der GitHub-Anbindung des Handys.
enum RepoWerkzeuge {
    private static let ordner = Pfade.heim.appendingPathComponent("proggs").path
    private static let zeilen = 400

    private static func fehler(_ t: String) -> WerkzeugErgebnis { WerkzeugErgebnis(text: t, fehler: true) }

    private static func text(_ r: Shell.Ergebnis, leer: String) -> WerkzeugErgebnis {
        if r.code != 0 {
            let t = [r.ausgabe, r.fehler].filter { !$0.isEmpty }.joined(separator: "\n")
            return fehler(t.isEmpty ? "Befehl fehlgeschlagen (\(r.code))." : t)
        }
        return WerkzeugErgebnis(text: r.ausgabe.isEmpty ? leer : r.ausgabe)
    }

    /// Kürzen geschieht hier statt mit „| head“: Eine Pipe würde Fehler von git verschlucken, und das Modell soll sehen, dass etwas fehlt.
    private static func begrenzt(_ r: Shell.Ergebnis, leer: String, hoechstens: Int, breite: Int = 300) -> WerkzeugErgebnis {
        var e = text(r, leer: leer)
        guard !e.fehler, !r.ausgabe.isEmpty else { return e }
        let liste = r.ausgabe.split(separator: "\n", omittingEmptySubsequences: false)
        var t = liste.prefix(hoechstens).map { String($0.prefix(breite)) }.joined(separator: "\n")
        if liste.count > hoechstens { t += "\n… gekürzt: \(liste.count - hoechstens) weitere Zeilen, enger eingrenzen." }
        e.text = t
        return e
    }

    private static func ausschnitt(_ inhalt: String, von: Int) -> WerkzeugErgebnis {
        let liste = inhalt.components(separatedBy: "\n")
        guard von <= liste.count else { return fehler("Die Datei hat nur \(liste.count) Zeilen.") }
        let bis = min(liste.count, von + zeilen - 1)
        var t = liste[(von - 1)..<bis].joined(separator: "\n")
        if bis < liste.count { t += "\n… Zeile \(von) bis \(bis) von \(liste.count). Weiter mit von_zeile \(bis + 1)." }
        return WerkzeugErgebnis(text: t)
    }

    /// Nur versionierte Dateien, die wirklich im Repo liegen: keine Symlinks nach außen, keine lokalen .env-Dateien.
    private static func dateiImRepo(_ pfad: String) async -> String? {
        let wurzel = URL(fileURLWithPath: ordner).resolvingSymlinksInPath().path
        let echt = URL(fileURLWithPath: ordner + "/" + pfad).resolvingSymlinksInPath().path
        guard echt.hasPrefix(wurzel + "/") else { return nil }
        let r = await Shell.zsh("git ls-files --error-unmatch -- \(Shell.zitiert(pfad))", ordner: ordner, sekunden: 20)
        return r.code == 0 ? echt : nil
    }

    /// Oberste Ebene aus dem Index, nicht aus dem Dateisystem: Unversionierte Ordner kann repo_lesen nicht lesen, und .github und Co. gehören dazu.
    private static func obersteEbene() async -> WerkzeugErgebnis {
        let r = await Shell.zsh("git -c core.quotepath=off ls-files", ordner: ordner, sekunden: 30)
        guard r.code == 0 else { return text(r, leer: "") }
        let e = RepoNichtGefunden.eintraege(lsFiles: r.ausgabe, nurOben: true)
        return WerkzeugErgebnis(text: e.isEmpty ? "Leer." : e.map { $0.pfad + ($0.ordner ? "/" : "") }.joined(separator: "\n"))
    }

    /// Leeres Ergebnis von suche oder verlauf: Gibt es den Pfad gar nicht, wäre „Nichts gefunden“ irreführend. Muster („*.swift“) sind keine Pfade.
    private static func leererPfad(_ pfad: String, zweig: String) async -> WerkzeugErgebnis? {
        guard !pfad.isEmpty, !pfad.hasPrefix(":"), pfad.rangeOfCharacter(from: CharacterSet(charactersIn: "*?[")) == nil else { return nil }
        return await nichtGefunden(pfad, zweig: zweig)
    }

    /// Hinweis statt Fehler bei geratenem Pfad (wie am Handy ab 1.8.1081). Die Einträge kommen nur aus git, nie aus dem Dateisystem:
    /// sonst stünden unversionierte Namen wie .env im Hinweis. nil = git versagt oder den Pfad gibt es doch; dann bleibt der ursprüngliche Fehler.
    /// [pfad] ist schon bereinigt (RepoPfad).
    private static func nichtGefunden(_ pfad: String, zweig: String) async -> WerkzeugErgebnis? {
        guard !pfad.isEmpty else { return nil }
        var name = zweig
        if zweig.isEmpty {
            let r = await Shell.zsh("git rev-parse --abbrev-ref HEAD", ordner: ordner, sekunden: 20)
            name = r.code == 0 ? r.ausgabe.trimmingCharacters(in: .whitespacesAndNewlines) : ""
            if name.isEmpty { name = "HEAD" }
        }
        // Einträge unter einem Projektordner (rekursiv) oder, mit nil, die oberste Ebene. Ohne Zweig aus dem Index wie datei und dateien
        // (auch neu vorgemerkte, noch nicht committete Dateien), mit Zweig aus dessen Stand.
        func liste(unter: String?) async -> [(pfad: String, ordner: Bool)]? {
            let befehl: String
            if zweig.isEmpty { befehl = "git --literal-pathspecs -c core.quotepath=off ls-files" + (unter.map { " -- " + Shell.zitiert($0) } ?? "") }
            else { befehl = "git -c core.quotepath=off ls-tree " + (unter.map { "-r -t \(Shell.zitiert(zweig)) -- \(Shell.zitiert($0))" } ?? Shell.zitiert(zweig)) }
            let r = await Shell.zsh(befehl, ordner: ordner, sekunden: 30)
            guard r.code == 0, !r.zeitAus else { return nil }
            if !zweig.isEmpty { return RepoNichtGefunden.eintraege(lsTree: r.ausgabe) }
            return RepoNichtGefunden.eintraege(lsFiles: r.ausgabe, nurOben: unter == nil)
        }
        func antwort(_ e: [(pfad: String, ordner: Bool)]) -> WerkzeugErgebnis? {
            RepoNichtGefunden.text(pfad: pfad, zweig: name, eintraege: e).map { WerkzeugErgebnis(text: $0) }
        }
        // Erst der Projektordner (oberste Ebene des Pfads) rekursiv, gibt es den nicht, die oberste Ebene des Repos.
        guard pfad.contains("/") else { return await liste(unter: nil).flatMap(antwort) }
        let oben = pfad.components(separatedBy: "/")[0]
        guard let baum = await liste(unter: oben) else { return nil }
        if !baum.isEmpty { return antwort(baum.contains { $0.pfad == oben } ? baum : baum + [(oben, true)]) }
        guard let wurzel = await liste(unter: nil) else { return nil }
        // Projektordner nur in anderer Schreibweise („jarvismac/…“): dessen Inhalt dazu, damit der Hinweis den richtigen Pfad nennt.
        guard let echt = wurzel.first(where: { $0.ordner && $0.pfad.caseInsensitiveCompare(oben) == .orderedSame })?.pfad,
              let richtig = await liste(unter: echt) else { return antwort(wurzel) }
        return antwort(wurzel + richtig.filter { $0.pfad != echt })
    }

    static let alle: [LokalesWerkzeug] = [
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "repo_lesen",
            beschreibung: "Jarvis am Mac: liest Franks Repo direkt aus ~/proggs, ohne die Grenzen der GitHub-Anbindung. aktion=projekte: oberste Ebene (jeder Ordner ist meist ein Projekt). dateien: alle Dateien eines Ordners (pfad; ohne pfad die oberste Ebene wie projekte), höchstens 800. datei: Inhalt einer versionierten Datei (pfad; je Aufruf \(zeilen) Zeilen, mit von_zeile weiterlesen). suche: Code-Suche im ganzen Repo oder unter pfad (anfrage), höchstens 200 Treffer. verlauf: letzte Commits, auf Wunsch nur für pfad, mit dem Stand gegenüber GitHub. prs: offene Pull Requests. Mit zweig liest du einen anderen Stand. Gekürzte Ergebnisse sind als gekürzt markiert. Nur lesen.",
            schema: ["type": "object", "properties": [
                "aktion": ["type": "string", "enum": ["projekte", "dateien", "datei", "suche", "verlauf", "prs"]],
                "pfad": ["type": "string", "description": "Pfad im Repo, zum Beispiel Jarvis oder Jarvis/app/build.gradle.kts"],
                "anfrage": ["type": "string", "description": "Für suche: Suchbegriff"],
                "von_zeile": ["type": "integer", "description": "Für datei: erste Zeile, Vorgabe 1"],
                "zweig": ["type": "string", "description": "Anderer Zweig oder Commit, Vorgabe: aktueller Stand am Mac"],
            ] as JSONObjekt, "required": ["aktion"]])) { a in
            // Ohne Vollzugriff bleibt der Weg über das Handy.
            guard await MainActor.run(body: { Einstellungen.shared.vollzugriff }) else { return await McpKlient.shared.rufe("repo_lesen", a) }
            let roh = a["pfad"] as? String ?? "", anfrage = a["anfrage"] as? String ?? ""
            guard let pfad = RepoPfad.normalisieren(roh, wurzel: ordner) else { return fehler("Ungültiger Pfad.") }
            guard !pfad.hasPrefix("~"), !pfad.hasPrefix("-") else { return fehler("pfad muss relativ zum Repo sein.") }
            guard let zweig = RepoPfad.zweig(a["zweig"] as? String ?? "") else { return fehler("Ungültiger Zweig.") }
            // Auch der rohe Pfad: Bereinigt fehlt ihm der führende Schrägstrich, an dem die Sperre einen absoluten Pfad erkennt.
            if let g = Tresor.sperre(roh, pfad, anfrage, zweig) { return g }
            // zweig wird Argument von git: erst prüfen, sonst ginge eine Option wie --output durch.
            if !zweig.isEmpty {
                let geprueft = await Shell.zsh("git rev-parse --verify --quiet --end-of-options \(Shell.zitiert(zweig + "^{commit}"))", ordner: ordner, sekunden: 20)
                guard geprueft.code == 0 else { return fehler("Zweig oder Commit „\(zweig)“ gibt es nicht.") }
            }
            let p = pfad.isEmpty ? "." : Shell.zitiert(pfad)
            let z = zweig.isEmpty ? "" : Shell.zitiert(zweig) + " "
            switch RepoPfad.aktion(a["aktion"] as? String ?? "", pfad: pfad) {
            case "projekte":
                if zweig.isEmpty { return await obersteEbene() }
                return text(await Shell.zsh("git ls-tree --name-only \(z)", ordner: ordner, sekunden: 20), leer: "Leer.")
            case "dateien":
                let b = zweig.isEmpty ? "git ls-files -- \(p)" : "git ls-tree -r --name-only \(z)-- \(p)"
                let r = await Shell.zsh(b, ordner: ordner, sekunden: 30)
                if r.code == 0, r.ausgabe.isEmpty, let h = await nichtGefunden(pfad, zweig: zweig) { return h }
                return begrenzt(r, leer: "Keine Dateien unter \(pfad).", hoechstens: 800)
            case "datei":
                guard !pfad.isEmpty else { return fehler("pfad fehlt.") }
                let von = max(1, a["von_zeile"] as? Int ?? 1)
                if !zweig.isEmpty {
                    let r = await Shell.zsh("git show \(Shell.zitiert(zweig + ":" + pfad))", ordner: ordner, sekunden: 30)
                    if r.code == 0 { return ausschnitt(r.ausgabe, von: von) }
                    if let h = await nichtGefunden(pfad, zweig: zweig) { return h }
                    return text(r, leer: "")
                }
                guard let echt = await dateiImRepo(pfad) else {
                    if let h = await nichtGefunden(pfad, zweig: "") { return h }
                    return fehler("„\(pfad)“ ist keine versionierte Datei im Repo.")
                }
                guard let inhalt = try? String(contentsOfFile: echt, encoding: .utf8) else { return fehler("„\(pfad)“ ist nicht als Text lesbar.") }
                return ausschnitt(inhalt, von: von)
            case "suche":
                guard !anfrage.isEmpty else { return fehler("anfrage fehlt.") }
                let r = await Shell.zsh("git grep -n -I -e \(Shell.zitiert(anfrage)) \(z)-- \(p)", ordner: ordner, sekunden: 60)
                // git grep endet mit 1, wenn es nichts findet; das ist kein Fehler.
                if r.code == 1 && r.fehler.isEmpty { return await leererPfad(pfad, zweig: zweig) ?? WerkzeugErgebnis(text: "Nichts gefunden.") }
                return begrenzt(r, leer: "Nichts gefunden.", hoechstens: 200, breite: 260)
            case "verlauf":
                let r = await Shell.zsh("git log -n 30 --date=short --format='%h %ad %s' \(z)-- \(p)", ordner: ordner, sekunden: 30)
                if r.code == 0, r.ausgabe.isEmpty, let h = await leererPfad(pfad, zweig: zweig) { return h }
                var e = text(r, leer: "Kein Verlauf.")
                if !e.fehler && zweig.isEmpty {
                    let stand = await Shell.zsh("git status -sb", ordner: ordner, sekunden: 20)
                    e.text = (stand.ausgabe.split(separator: "\n").first.map(String.init) ?? "") + "\n" + e.text
                }
                return e
            case "prs":
                return text(await Shell.zsh("gh pr list --limit 30", ordner: ordner, sekunden: 40), leer: "Keine offenen Pull Requests.")
            default:
                return fehler("Unbekannte aktion.")
            }
        },
        LokalesWerkzeug(definition: WerkzeugDefinition(
            name: "cli_frage",
            beschreibung: "Jarvis am Mac: fragt im Hintergrund das Claude-Code-CLI in ~/proggs, ohne Fenster. Es kann nur Dateien lesen und suchen, nichts ändern und nichts ausführen; ~/SK ist gesperrt. Für Fragen zum Repo und Prüfungen, die mehrere Dateien brauchen: „Wie funktioniert …?“, „Ist … schon eingebaut?“, „Wo steckt der Fehler?“. Dauert bis zu zehn Minuten und kostet Abo-Kontingent. Einzelne Dateien liest du schneller mit repo_lesen. Zum Ändern von Code eine Sitzung mit openlauncher_sitzung starten oder programmieren.",
            schema: ["type": "object", "properties": [
                "frage": ["type": "string", "description": "Die vollständige, für sich allein verständliche Frage"],
                "modell": ["type": "string", "description": "sonnet (Vorgabe), opus oder haiku"],
            ] as JSONObjekt, "required": ["frage"]])) { a in
            guard await MainActor.run(body: { Einstellungen.shared.vollzugriff }) else {
                return fehler("Vollzugriff ist in den Einstellungen ausgeschaltet. Frank muss ihn einschalten (Einstellungen → Mac).")
            }
            let frage = a["frage"] as? String ?? ""
            guard !frage.isEmpty else { return fehler("frage fehlt.") }
            if let g = Tresor.sperre(frage) { return g }
            let modell = ["sonnet", "opus", "haiku"].first { $0 == a["modell"] as? String } ?? "sonnet"
            let voll = frage + "\n\nAntworte auf Deutsch und knapp."
            // Dieselbe Anmeldung wie die Sitzungen aus dem OpenLauncher, aber ohne dessen Einstellungen: Dort stünde der Modus „Rechte umgehen“,
            // dazu kämen Hooks und MCP-Server. Die Sperre gilt erst durch --tools und dontAsk, der Fragetext allein schützt nichts.
            let profil = Pfade.heim.appendingPathComponent("proggs/OpenLauncher/Profiles/ClaudeCodeMac/minimal").path
            let sperre = "Read(/" + Pfade.heim.appendingPathComponent("SK").path + "/**)"
            let befehl = "CLAUDE_CONFIG_DIR=\(Shell.zitiert(profil)) claude -p \(Shell.zitiert(voll)) --output-format text --model \(modell)"
                + " --setting-sources project --strict-mcp-config --permission-mode dontAsk --tools 'Read,Grep,Glob' --disallowedTools \(Shell.zitiert(sperre))"
            let r = await Shell.zsh(befehl, ordner: ordner, sekunden: 600)
            if r.zeitAus { return fehler("Das CLI hat in zehn Minuten nicht geantwortet. Für so große Fragen openlauncher_sitzung nehmen.") }
            return text(r, leer: "Das CLI hat nichts geantwortet.")
        },
    ]
}
