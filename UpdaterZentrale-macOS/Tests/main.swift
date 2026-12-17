// Prüfprogramm der Updater-Zentrale macOS (Start: tools/test.sh, mit --dialog auch das Fenster ohne Antwort). Nur lesend:
// brew info, Katalog, reine Logik. Nie HauptViewModel.allePruefen() von hier aufrufen: Das schreibt in die echten Protokolle und
// übergäbe gescheiterte Prüfungen an eine Claude-Sitzung. Neue Fälle unten als pruefe(…) ergänzen.
import AppKit
nonisolated(unsafe) var fehler = 0
func pruefe(_ ok: Bool, _ text: String) { print((ok ? "  OK     " : "  FEHLER ") + text); if !ok { fehler += 1 } }
let app = NSApplication.shared
app.setActivationPolicy(.accessory)
Task { @MainActor in
    let (katalog, problem) = Katalogdienst.laden()
    print("Katalog:", katalog.programme.count, problem ?? "ok")
    let brew = katalog.programme.filter { $0.art == "brew" }
    let still = Fortschritt { _ in }
    let b = BrewAktualisierer()
    var t = Date()
    let stand = await BrewSammelstand.laden(katalog.programme)
    let dauer = Date().timeIntervalSince(t)
    let fehlt = brew.filter { e in (e.formel?.istLeer ?? true) ? stand.cask(e.cask ?? "") == nil : stand.formel(e.formel!) == nil }.map(\.id)
    pruefe(fehlt.isEmpty, "Sammelabfrage kennt alle \(brew.count) Karten (\(String(format: "%.2f", dauer)) s) \(fehlt)")
    func alle() async -> [String: PruefErgebnis] {
        await withTaskGroup(of: (String, PruefErgebnis).self) { g in
            for e in brew { g.addTask { (e.id, await b.pruefen(e, still)) } }
            var r: [String: PruefErgebnis] = [:]
            for await (id, p) in g { r[id] = p }
            return r
        }
    }
    t = Date(); let gebuendelt = await BrewSammelstand.$aktuell.withValue(stand) { await alle() }
    let t1 = Date().timeIntervalSince(t)
    t = Date(); let einzeln = await alle()
    let t2 = Date().timeIntervalSince(t)
    let anders = einzeln.filter { id, p in let q = gebuendelt[id]!; return q.zustand != p.zustand || q.installierteVersion != p.installierteVersion || q.verfuegbareVersion != p.verfuegbareVersion }
    pruefe(anders.isEmpty, "gebündelt = einzeln für alle Karten (\(String(format: "%.2f", t1)) s statt \(String(format: "%.2f", t2)) s) \(anders.keys)")
    for (id, p) in einzeln.sorted(by: { $0.key < $1.key }) where p.zustand != .aktuell { print("   ", id, p.zustand, p.installierteVersion, p.verfuegbareVersion, p.meldung) }
    let studio = katalog.programme.first { $0.id == "android-studio" }!
    pruefe(Pfade.versionAusDatei(studio.versionsDatei, studio.versionsDateiMuster).hasPrefix("2026."), "Android Studio genau: \(Pfade.versionAusDatei(studio.versionsDatei, studio.versionsDateiMuster)), Karte \(einzeln["android-studio"]!.installierteVersion)")
    let fp = await BrewSammelstand.$aktuell.withValue(stand) { () async -> String in
        let vorher = Date(); let f = await b.fingerabdruck(brew.first { $0.id == "fd" }!); print("    Fingerabdruck fd", f, String(format: "%.2f s (frisch, nicht gemerkt)", Date().timeIntervalSince(vorher))); return f }
    pruefe(!fp.istLeer, "Fingerabdruck liest auch während einer Sammelprüfung frisch")
    // JSON mit Vorspann und Warnung
    let j = BefehlErgebnis(exitCode: 0, ausgabe: "x", abgelaufen: false, standardAusgabe: "==> Downloading\n{\"formulae\":[{\"name\":\"a\"}]}\n")
    pruefe((BrewAktualisierer.jsonObjekt(j)?["formulae"] as? [Any])?.count == 1, "JSON hinter einer Download-Zeile wird gelesen")
    let warn = await Kommandozeile.ausfuehren("/bin/sh", ["-c", "echo '{\"a\":1}'; echo 'Warning: x' >&2; printf '\\377z'"], zeitlimit: 10)
    pruefe(warn.standardAusgabe.hasPrefix("{\"a\":1}") && !warn.standardAusgabe.contains("Warning") && warn.ausgabe.contains("Warning"), "stdout getrennt, ungültiges Byte leert die Ausgabe nicht")
    // Ausstehende KI-Sitzung
    var offen = UpdateBericht(); offen.zeit = Date().addingTimeInterval(-3600); offen.versionNachher = "aaa"
    func ki(_ status: String, _ vor: TimeInterval) -> PruefErgebnis {
        let iso = ISO8601DateFormatter(); iso.timeZone = .current
        return KiModelleAktualisierer.einordnen(["zustand": "aktuell", "text": "x", "nichtUebernommen": [["zeit": iso.string(from: Date().addingTimeInterval(-vor)), "name": "GPT", "status": status, "grund": "g"]]], BefehlErgebnis(exitCode: 0, ausgabe: "", abgelaufen: false))
    }
    pruefe(UpdateKette.stagedUrteil(offen, jetzt: "bbb", pruefung: ki("fehler", 60), zeitpunkt: Date())?.ergebnis == .fehlgeschlagen, "Sitzung meldet fehler → fehlgeschlagen statt bestätigt")
    pruefe(UpdateKette.stagedUrteil(offen, jetzt: "bbb", pruefung: ki("spaeter", 60), zeitpunkt: Date())?.ergebnis == .abgebrochen, "Sitzung meldet später → nicht eingebaut")
    pruefe(UpdateKette.stagedUrteil(offen, jetzt: "bbb", pruefung: ki("fehler", 86400), zeitpunkt: Date())?.ergebnis == .erfolgreich, "alter Fehler zählt nicht gegen einen neuen Lauf")
    // CLI ohne lesbare Version
    var cli = studio; cli.art = "cli"; cli.appPfad = nil; cli.exePfad = "/usr/bin/false"; cli.versionsArgumente = "--version"; cli.npmPaket = "npm"; cli.pruefArgumente = nil
    let c = await CliAktualisierer().pruefen(cli, still)
    pruefe(c.zustand == .fehler && c.verfuegbareVersion.isEmpty, "gescheitertes --version kündigt kein Update an: \(c.meldung)")
    // Aufräumen
    let tmp = NSTemporaryDirectory() + "uz-logs-\(UUID().uuidString)"; Pfade.ordnerAnlegen(tmp)
    let alt = Date().addingTimeInterval(-40 * 86400)
    for (n, zeit) in [("updates-2026-10-01.log", alt), ("diagnose-2026-10-01.jsonl", alt), ("updates-2026-10-02.log", Date()), ("verlauf.jsonl", alt), ("updates-2026-12-17.log", alt)] {
        FileManager.default.createFile(atPath: tmp + "/" + n, contents: Data(), attributes: nil); try? FileManager.default.setAttributes([.modificationDate: zeit], ofItemAtPath: tmp + "/" + n) }
    Diagnose.aufraeumen(tmp)
    let da = Set((try? FileManager.default.contentsOfDirectory(atPath: tmp)) ?? [])
    pruefe(da == ["updates-2026-10-02.log", "verlauf.jsonl", "updates-2026-12-17.log"], "Aufräumen nach Name und Schreibzeit: \(da.sorted())")
    if CommandLine.arguments.contains("--dialog") {
        let f = NSAlert(); f.messageText = "Selbsttest der Update-Zentrale"; f.informativeText = "Schließt sich nach zwei Sekunden von selbst."; f.addButton(withTitle: "Nein"); f.addButton(withTitle: "Ja")
        let v = Date(); let a = Dialoge.zeigen(f, hoechstens: 2)
        pruefe(a == .abort && Date().timeIntervalSince(v) < 6, "Fenster ohne Antwort schließt sich (\(String(format: "%.1f", Date().timeIntervalSince(v))) s) und gilt nicht als Ja")
    }
    exit(fehler == 0 ? 0 : 1)
}
app.run()
