import AppKit
import Foundation
import SwiftUI

/// Ein Teil aus dem Drucker-Skill am Handy oder Tablet, wie es die Übersicht zeigt.
struct HandyTeil: Identifiable, Equatable {
    let id: String
    let name: String
    let stand: String
    let geaendert: Int64
    let fotos: Int
    let abgeschickt: Bool
    let modell: Bool
    let bild: String
    let artefakt: String
    let geraet: String

    init(_ o: JSONObjekt) {
        id = o["drucker_id"] as? String ?? ""
        name = o["name"] as? String ?? "Teil"
        stand = o["stand"] as? String ?? ""
        geaendert = (o["geaendert"] as? NSNumber)?.int64Value ?? 0
        fotos = (o["fotos"] as? NSNumber)?.intValue ?? 0
        abgeschickt = o["abgeschickt"] as? Bool ?? false
        modell = o["modell"] as? Bool ?? false
        bild = o["bild"] as? String ?? ""
        artefakt = o["artefakt"] as? String ?? ""
        geraet = o["geraet"] as? String ?? ""
    }
}

/// Der Drucker-Skill des Handys und Tablets am Mac (Windows `Cad/DruckerHandy.cs`): dieselbe Liste, die Beschreibungen und Fotos, der Weg zum
/// CAD Skill und das Artefakt (die Maß-Seite, auf jedem Gerät dieselbe; sie liegt auf Franks Server). Gespeichert ist alles am Handy; hier liegt
/// nur eine Kopie der Liste und der Bilder, damit sie auch ohne Handy da ist.
@MainActor @Observable final class DruckerHandy {
    static let shared = DruckerHandy()
    /// Vorsilbe in `CadSkillZustand.entwurfId` für ein Teil vom Handy (die eigenen Entwürfe haben keine).
    nonisolated static let vorsilbe = "handy:"

    private(set) var teile: [HandyTeil] = []
    private(set) var laedt = false
    /// Warum die Liste gerade nicht frisch ist; leer = alles da.
    private(set) var meldung = ""
    private(set) var einzelheiten: [String: JSONObjekt] = [:]
    /// Teil, dessen Artefakt gerade aufgeht.
    private(set) var startet: String?

    @ObservationIgnored private var roh: [JSONObjekt] = []
    @ObservationIgnored private var zuletzt = Date.distantPast
    @ObservationIgnored private var zuletztGesendet = Date.distantPast

    private static let ordner: URL = {
        let u = Pfade.unterstuetzung.appendingPathComponent("cad-handy", isDirectory: true)
        try? FileManager.default.createDirectory(at: u, withIntermediateDirectories: true)
        return u
    }()
    private static var listenDatei: URL { ordner.appendingPathComponent("teile.json") }

    private init() {
        if let d = try? Data(contentsOf: Self.listenDatei), let l = JSON.objekt(d)?["teile"] as? [JSONObjekt] {
            roh = l
            teile = l.map(HandyTeil.init)
        }
    }

    func teil(_ id: String) -> HandyTeil? { teile.first { $0.id == id } }

    /// Liste vom Handy und Tablet holen, höchstens alle 20 Sekunden (außer erzwingen).
    func laden(erzwingen: Bool = false) async {
        if laedt || (!erzwingen && Date().timeIntervalSince(zuletzt) < 20) { return }
        laedt = true
        defer { laedt = false }
        let e = await McpKlient.shared.rufe("drucker_auftrag_lesen", ["alle": true], sekunden: 40)
        guard !e.fehler, let s = e.struktur, var neu = s["teile"] as? [JSONObjekt] else {
            meldung = "Handy gerade nicht erreichbar, das ist der letzte Stand."
            return
        }
        // Ist ein Gerät nicht verbunden, bleiben seine Teile aus dem letzten Stand stehen.
        let fehlt = s["fehlt"] as? [String] ?? []
        let da = Set(neu.compactMap { $0["drucker_id"] as? String })
        neu += roh.filter { fehlt.contains($0["geraet"] as? String ?? "") && !da.contains($0["drucker_id"] as? String ?? "") }
        neu.sort { (($0["geaendert"] as? NSNumber)?.int64Value ?? 0) > (($1["geaendert"] as? NSNumber)?.int64Value ?? 0) }
        roh = neu
        teile = neu.map(HandyTeil.init)
        try? JSON.daten(["teile": neu] as JSONObjekt).write(to: Self.listenDatei, options: .atomic)
        zuletzt = Date()
        meldung = fehlt.isEmpty || neu.isEmpty ? "" : fehlt.joined(separator: " und ") + " gerade nicht verbunden, von dort gilt der letzte Stand."
        alleSenden()
    }

    func einzelheitenLaden(_ id: String) async {
        let e = await McpKlient.shared.rufe("drucker_auftrag_lesen", ["drucker_id": id], sekunden: 40)
        if !e.fehler, let s = e.struktur { einzelheiten[id] = s }
    }

    /// Bild eines Teils aus der Kopie, sonst vom Handy. foto leer = Titelbild (Foto, sonst das 3D-Modell).
    nonisolated static func bild(_ id: String, kennung: String, foto: String = "") async -> NSImage? {
        if kennung.isEmpty { return nil }
        let name = String("\(id)_\(foto.isEmpty ? "titel_" : "")\(kennung)".map { $0.isLetter || $0.isNumber || $0 == "_" ? $0 : "-" }) + ".bild"
        let ziel = await ordner
        let datei = ziel.appendingPathComponent(name)
        if let b = NSImage(contentsOf: datei) { return b }
        var a: JSONObjekt = ["drucker_id": id, "kante": foto.isEmpty ? 256 : 640]
        if !foto.isEmpty { a["foto"] = foto }
        // Höchstens zwei Bilder zugleich: Das Handy lässt je Werkzeug nur vier Läufe zu und weist weitere sofort ab.
        await BildSperre.shared.nehmen()
        var daten: Data?
        for versuch in 0..<3 where daten == nil && !Task.isCancelled {
            if versuch > 0 { try? await Task.sleep(for: .seconds(4 * versuch)) }
            let e = await McpKlient.shared.rufe("drucker_bild_lesen", a, sekunden: 60)
            if !e.fehler, let s = e.struktur?["inhalt_base64"] as? String { daten = Data(base64Encoded: s) }
        }
        await BildSperre.shared.geben()
        guard let d = daten else { return nil }
        if foto.isEmpty {
            for alt in (try? FileManager.default.contentsOfDirectory(at: ziel, includingPropertiesForKeys: nil)) ?? [] where alt.lastPathComponent.hasPrefix("\(id)_titel_") { try? FileManager.default.removeItem(at: alt) }
        }
        try? d.write(to: datei, options: .atomic)
        return NSImage(data: d)
    }

    /// Ergänzung oder „alles neu einlesen“ über das Handy an den CAD Skill. Liefert, ob es geklappt hat, und den Satz für Frank;
    /// sitzungLaeuft = nichts geschickt, weil noch eine Sitzung am Teil arbeitet (nach Franks Ja mit trotzdem erneut aufrufen).
    /// wahl = nichts geschickt, weil mehrere Rechner online sind (nach Franks Wahl mit rechner erneut aufrufen).
    func abschicken(_ id: String, text: String, neu: Bool, trotzdem: Bool = false, rechner: String = "") async -> (ok: Bool, text: String, sitzungLaeuft: Bool, wahl: [RechnerWahl]) {
        var a: JSONObjekt = ["drucker_id": id, "art": neu ? "neu_einlesen" : "ergaenzung"]
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !t.isEmpty { a["text"] = t }
        if trotzdem { a["trotzdem"] = true }
        if !rechner.isEmpty { a["rechner"] = rechner }
        let e = await McpKlient.shared.rufe("drucker_abschicken", a, sekunden: 90)
        Task {
            try? await Task.sleep(for: .seconds(2.5))
            await einzelheitenLaden(id)
            await laden(erzwingen: true)
        }
        if e.fehler, e.text.hasPrefix("Handy-Jarvis nicht erreichbar") || e.text.hasPrefix("Jarvis hat den Auftrag erhalten") {
            return (false, "Das Handy hat nicht geantwortet. Bitte am Handy nachsehen, ob es angekommen ist, bevor du es noch einmal schickst.", false, [])
        }
        let wahl = (e.struktur?["rechner_wahl"] as? [JSONObjekt] ?? []).map { RechnerWahl(id: $0["kennung"] as? String ?? "", titel: $0["titel"] as? String ?? "") }
        return (!e.fehler, e.text, e.struktur?["sitzung_laeuft"] as? Bool ?? false, wahl)
    }

    /// Öffnet das Artefakt eines Teils im Browser und richtet im Hintergrund ein, dass „An PrusaSlicer senden“ PrusaSlicer hier öffnet. nil = geöffnet.
    func artefaktOeffnen(_ id: String) async -> String? {
        if startet != nil { return nil }
        startet = id
        defer { startet = nil }
        var (ok, text) = await Self.holen([id], sekunden: 300)
        // Ohne CAD Skill oder Node auf diesem Mac geht die Seite trotzdem auf, nur PrusaSlicer nicht.
        if !ok, let adresse = teil(id)?.artefakt, adresse.hasPrefix("https://"), let u = URL(string: adresse) { ok = NSWorkspace.shared.open(u) }
        log("aktion", "Artefakt " + (ok ? "geöffnet" : "nicht geöffnet"), wo: "Drucker-Skill", ergebnis: ok ? nil : text)
        return ok ? nil : text
    }

    /// Projekte dieses Rechners, die auf dem Server noch fehlen, im Hintergrund hinschicken (höchstens alle zehn Minuten), damit sie überall aufgehen.
    private func alleSenden() {
        if Date().timeIntervalSince(zuletztGesendet) < 600 { return }
        zuletztGesendet = Date()
        Task.detached {
            guard CadProjekte.alle().contains(where: { !$0.druckerId.isEmpty }) else { return }
            let (ok, text) = await Self.holen(["--alle-senden"], sekunden: 600)
            log("system", "Drucker-Skill: " + text, wo: "Drucker-Skill", fehler: ok ? nil : text)
        }
    }

    /// Startet holen.mjs; Ergebnis über eine Datei, denn der Helfer der Seite läuft weiter und hielte eine umgeleitete Ausgabe offen.
    nonisolated private static func holen(_ argumente: [String], sekunden: Double) async -> (Bool, String) {
        guard let skript = CadProjekte.skript("holen.mjs") else { return (false, "Der CAD Skill liegt nicht auf diesem Rechner oder ist zu alt (cad-skill/scripts/holen.mjs fehlt).") }
        let ergebnis = Pfade.temp.appendingPathComponent("holen-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(at: ergebnis) }
        let l = Process()
        l.executableURL = URL(fileURLWithPath: "/usr/bin/env")
        l.arguments = ["node", skript.path] + argumente + ["--ergebnis", ergebnis.path]
        l.environment = await CadProjekte.umgebung()
        l.standardInput = FileHandle.nullDevice; l.standardOutput = FileHandle.nullDevice; l.standardError = FileHandle.nullDevice
        do { try l.run() } catch { return (false, "Node ließ sich nicht starten.") }
        // Das Ergebnis steht da, sobald die Seite offen ist; danach richtet das Skript noch die Übergabe an PrusaSlicer ein.
        let ende = Date().addingTimeInterval(sekunden)
        while !FileManager.default.fileExists(atPath: ergebnis.path), l.isRunning, Date() < ende { try? await Task.sleep(for: .milliseconds(150)) }
        if let d = try? Data(contentsOf: ergebnis), let o = JSON.objekt(d) { return (o["ok"] as? Bool ?? false, o["meldung"] as? String ?? "") }
        if l.isRunning { return (false, "Das Artefakt antwortet nicht. Bitte gleich noch einmal versuchen.") }
        return (false, l.terminationStatus == 127 ? "Node ist auf diesem Rechner nicht installiert (oder nicht im Pfad)." : "Das Artefakt ließ sich nicht öffnen.")
    }

    /// Das Teil vom Handy zu einem gesprochenen Namen; der genaue Name geht vor. Mehrere Treffer = Rückfrage.
    func zuName(_ name: String) -> (teil: HandyTeil?, frage: String?) {
        let n = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if n.isEmpty { return (nil, nil) }
        var treffer = teile.filter { $0.name.caseInsensitiveCompare(n) == .orderedSame }
        if treffer.isEmpty { treffer = teile.filter { $0.name.range(of: n, options: .caseInsensitive) != nil } }
        if treffer.count > 1 { return (nil, "Mehrere Teile passen zu „\(n)“: " + treffer.prefix(8).map { "„\($0.name)“ (\($0.stand))" }.joined(separator: ", ") + ". Frag Frank, welches er meint.") }
        return (treffer.first, nil)
    }
}

/// Lässt höchstens zwei Bildabrufe gleichzeitig zu; die übrigen warten.
private actor BildSperre {
    static let shared = BildSperre()
    private var frei = 2
    private var wartende: [CheckedContinuation<Void, Never>] = []
    func nehmen() async {
        if frei > 0 { frei -= 1; return }
        await withCheckedContinuation { wartende.append($0) }
    }
    func geben() { if wartende.isEmpty { frei += 1 } else { wartende.removeFirst().resume() } }
}

/// Bild eines Teils vom Handy; lädt neben der Oberfläche.
struct HandyBildKachel: View {
    let id: String
    let kennung: String
    var foto = ""
    let groesse: CGFloat
    @State private var bild: NSImage?
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 12).fill(Farbe.glas(0.08))
            if let bild { Image(nsImage: bild).resizable().scaledToFill() }
            else { Image(systemName: "square.stack.3d.up.fill").font(.system(size: groesse / 3)).foregroundStyle(Farbe.text3) }
        }
        .frame(width: groesse, height: groesse)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .task(id: kennung) {
            // Handy gerade aus: jede Minute von selbst wieder, solange die Kachel zu sehen ist.
            while !Task.isCancelled && !kennung.isEmpty {
                if let b = await DruckerHandy.bild(id, kennung: kennung, foto: foto) { bild = b; return }
                try? await Task.sleep(for: .seconds(60))
            }
        }
    }
}

struct ArtefaktKnopf: View {
    let id: String
    let fehler: (String) -> Void
    @State private var handy = DruckerHandy.shared
    var body: some View {
        if handy.startet == id {
            HStack(spacing: 8) { ProgressView().controlSize(.small); Text("Artefakt wird geöffnet …").font(.jarvis(13)).foregroundStyle(Farbe.haupt) }
        } else {
            KapselKnopf(symbol: "arrow.up.forward.app", titel: "Artefakt öffnen", hervorgehoben: true) {
                Task { if let grund = await handy.artefaktOeffnen(id) { fehler(grund) } }
            }
        }
    }
}

/// Die Teile vom Handy und Tablet in der Übersicht des Drucker-Skills.
struct HandyTeileListe: View {
    let fehler: (String) -> Void
    @State private var handy = DruckerHandy.shared
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Text("Vom Handy und Tablet").font(.jarvis(18, .bold))
                if handy.laedt { ProgressView().controlSize(.small) }
                Spacer()
                RundKnopf(symbol: "arrow.clockwise", hilfe: "Neu vom Handy laden", groesse: 28) { Task { await handy.laden(erzwingen: true) } }
            }
            if !handy.meldung.isEmpty { Text(handy.meldung).font(.jarvis(13)).foregroundStyle(Farbe.warnung) }
            if handy.teile.isEmpty {
                Text(handy.laedt ? "Teile werden geladen …" : "Noch keine Teile im Drucker-Skill am Handy.").font(.jarvis(13)).foregroundStyle(Farbe.text2)
            }
            ForEach(handy.teile) { zeile($0) }
        }
        .task { await handy.laden() }
    }

    private func zeile(_ t: HandyTeil) -> some View {
        GlasKarte(ecke: 18, abstand: 12) {
            HStack(spacing: 12) {
                HStack(spacing: 12) {
                    HandyBildKachel(id: t.id, kennung: t.bild, groesse: 72)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(t.name).font(.jarvis(17, .semibold)).foregroundStyle(Farbe.text)
                        Text(t.stand).font(.jarvis(13)).foregroundStyle(Farbe.text2)
                        Text(CadBildschirm.zeit(t.geaendert) + (t.geraet.isEmpty ? "" : " · " + t.geraet)).font(.jarvis(12)).foregroundStyle(Farbe.text3)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
                .onTapGesture { CadSkillStart.zeigen(DruckerHandy.vorsilbe + t.id) }
                if t.modell { ArtefaktKnopf(id: t.id, fehler: fehler) }
            }
        }
    }
}

/// Ein Rechner, der gerade online ist und das Teil konstruieren kann (id: mac, windows, power).
struct RechnerWahl: Identifiable, Sendable {
    let id: String
    let titel: String
}

/// Ein Teil vom Handy: Artefakt öffnen, Fotos und Beschreibungen ansehen, Ergänzung oder alles noch einmal an den CAD Skill schicken.
struct HandyTeilAnsicht: View {
    let id: String
    let fehler: (String) -> Void
    @State private var handy = DruckerHandy.shared
    @State private var ergaenzung = ""
    @State private var sendet = false
    @State private var ergebnis: (ok: Bool, text: String)?
    @State private var neuFrage = false
    @State private var laeuftFrage = false
    @State private var rechnerFrage = false
    @State private var wahl: [RechnerWahl] = []
    /// Was gerade abgeschickt wird; die Rückfragen setzen genau das fort.
    @State private var auftrag: (neu: Bool, trotzdem: Bool, rechner: String) = (false, false, "")

    private func abschnitt<I: View>(_ titel: String, @ViewBuilder _ inhalt: () -> I) -> some View {
        GlasKarte(ecke: 18, abstand: 14) {
            VStack(alignment: .leading, spacing: 8) { Text(titel).font(.jarvis(16, .bold)); inhalt() }.frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    var body: some View {
        let t = handy.teil(id), d = handy.einzelheiten[id]
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 8) {
                RundKnopf(symbol: "chevron.left", hilfe: "Zurück", groesse: 36) { CadSkillStart.uebersicht() }
                VStack(alignment: .leading, spacing: 2) {
                    Text(t?.name ?? "Drucker-Skill").font(.jarvis(24, .bold)).lineLimit(1)
                    Text(t?.stand ?? "Dieses Teil ist nicht mehr da.").font(.jarvis(13)).foregroundStyle(Farbe.text2)
                }
            }
            if let t {
                artefakt(t)
                if let druck = d?["druck"] as? [JSONObjekt], !druck.isEmpty { druckKarte(druck) }
                if let namen = d?["foto_namen"] as? [String], !namen.isEmpty { fotoKarte(t, namen) }
                if let texte = d?["beschreibungen"] as? [JSONObjekt], !texte.isEmpty { textKarte(texte) }
                senden(t)
            }
        }
        .task(id: id) { await handy.einzelheitenLaden(id) }
        .alert("Es läuft noch eine Sitzung", isPresented: $laeuftFrage) {
            Button(auftrag.neu ? "Trotzdem neu einlesen" : "Trotzdem abschicken") { abschicken(neu: auftrag.neu, trotzdem: true, rechner: auftrag.rechner) }
            Button("Abbrechen", role: .cancel) {}
        } message: {
            Text("An diesem Teil arbeitet gerade noch eine Sitzung, oder sie wartet auf deine Antwort. Zwei zugleich überschreiben sich gegenseitig. Lass sie besser erst fertig werden.")
        }
        .alert("An welchen Rechner?", isPresented: $rechnerFrage) {
            ForEach(wahl) { r in Button(r.titel) { abschicken(neu: auftrag.neu, trotzdem: auftrag.trotzdem, rechner: r.id) } }
            Button("Abbrechen", role: .cancel) {}
        } message: {
            Text("Diese Rechner sind gerade online. Der gewählte konstruiert das Teil und öffnet dort die Maß-Seite.")
        }
        .alert("Alles neu einlesen?", isPresented: $neuFrage) {
            Button("Neu einlesen") { abschicken(neu: true) }
            Button("Abbrechen", role: .cancel) {}
        } message: {
            Text("Alle \(t?.fotos ?? 0) Fotos und alle Beschreibungen gehen noch einmal an den CAD Skill. Er konstruiert das Teil von Grund auf neu; die neue Form ersetzt die alte. Deine gemessenen Maße gelten weiter.")
        }
    }

    private func artefakt(_ t: HandyTeil) -> some View {
        let text = t.modell ? "Dieselbe Seite wie bisher: Modell drehen, Maße eintragen, an PrusaSlicer senden. Sie liegt auf deinem Server und geht auch Tage später auf jedem Rechner, am Handy und am Tablet auf, immer mit der neuesten Form."
            : t.abgeschickt ? "Der CAD Skill hat das Teil noch nicht zurückgeschickt. Danach lässt sich hier das Artefakt öffnen." : "Noch nicht abgeschickt. Danach lässt sich hier das Artefakt öffnen."
        return abschnitt("Artefakt") {
            HStack(alignment: .top, spacing: 16) {
                HandyBildKachel(id: t.id, kennung: t.bild, groesse: 150)
                VStack(alignment: .leading, spacing: 10) {
                    if t.modell { ArtefaktKnopf(id: t.id, fehler: fehler) }
                    Text(text).font(.jarvis(13)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
                    if t.modell && t.artefakt.isEmpty {
                        Text("Noch nicht auf dem Server: Öffne einmal den Drucker-Skill in Jarvis auf dem Rechner, auf dem das Teil entstanden ist.")
                            .font(.jarvis(13)).foregroundStyle(Farbe.warnung).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
    }

    private func druckKarte(_ druck: [JSONObjekt]) -> some View {
        abschnitt("Druck") {
            ForEach(Array(druck.enumerated()), id: \.offset) { _, x in
                HStack(spacing: 8) {
                    Text(x["name"] as? String ?? "").font(.jarvis(14)).foregroundStyle(Farbe.text2).frame(width: 130, alignment: .leading)
                    Text(x["wert"] as? String ?? "").font(.jarvis(14, .semibold))
                }
            }
        }
    }

    private func fotoKarte(_ t: HandyTeil, _ namen: [String]) -> some View {
        abschnitt("Fotos (\(namen.count))") {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) { ForEach(namen, id: \.self) { n in HandyBildKachel(id: t.id, kennung: n, foto: n, groesse: 110) } }
            }
        }
    }

    private func textKarte(_ texte: [JSONObjekt]) -> some View {
        abschnitt("Beschreibung") {
            ForEach(Array(texte.enumerated()), id: \.offset) { _, x in
                Text(((x["zeit"] as? String).map { $0 + ": " } ?? "Noch nicht abgeschickt: ") + (x["text"] as? String ?? ""))
                    .font(.jarvis(14)).textSelection(.enabled).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func senden(_ t: HandyTeil) -> some View {
        abschnitt(t.abgeschickt ? "Ergänzung" : "Abschicken") {
            TextField("Was soll anders werden? Die Ergänzung wird mit eingearbeitet …", text: $ergaenzung, axis: .vertical)
                .textFieldStyle(.plain).font(.jarvis(14)).lineLimit(3...10)
                .padding(.horizontal, 14).padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.glas(0.06)))
            if sendet {
                HStack(spacing: 8) { ProgressView().controlSize(.small); Text("Wird über das Handy abgeschickt …").font(.jarvis(13)).foregroundStyle(Farbe.text2) }
            } else {
                HStack(spacing: 8) {
                    KapselKnopf(symbol: "arrow.up", titel: t.abgeschickt ? "Ergänzung an den CAD Skill abschicken" : "An den CAD Skill abschicken", hervorgehoben: true) { abschicken(neu: false) }
                    if t.abgeschickt { KapselKnopf(symbol: "arrow.clockwise", titel: "Alles neu einlesen und abschicken") { neuFrage = true } }
                }
            }
            if let ergebnis { Text(ergebnis.text).font(.jarvis(13)).foregroundStyle(ergebnis.ok ? Farbe.gruen : Farbe.rot).fixedSize(horizontal: false, vertical: true) }
            Text("Die geänderte Form ersetzt danach die bisherige, hier und am Handy. Neue Fotos machst du am Handy im selben Teil.").font(.jarvis(12)).foregroundStyle(Farbe.text3)
        }
    }

    private func abschicken(neu: Bool, trotzdem: Bool = false, rechner: String = "") {
        if sendet { return }
        auftrag = (neu, trotzdem, rechner)
        let text = ergaenzung
        sendet = true
        ergebnis = nil
        Task {
            let e = await handy.abschicken(id, text: text, neu: neu, trotzdem: trotzdem, rechner: rechner)
            sendet = false
            if !e.wahl.isEmpty { wahl = e.wahl; rechnerFrage = true; return }
            if e.sitzungLaeuft { laeuftFrage = true; return }
            ergebnis = (e.ok, e.text)
            if e.ok && ergaenzung == text { ergaenzung = "" }
        }
    }
}
