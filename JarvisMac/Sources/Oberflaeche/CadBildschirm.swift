import AppKit
import SwiftUI
import UniformTypeIdentifiers

/// Drucker-Skill (früher „CAD Skill“): Übersicht der Entwürfe und der vollständige Arbeitsablauf je Teil (Handy `ui/CadBildschirm.kt`, Windows `Cad/CadBildschirm.cs`).
/// Am Mac ein eigener Bereich in der Leiste; Fotos kommen per „Fotos auswählen …“, Bildschirmfoto oder Ziehen statt Kamera und Galerie.
struct CadBildschirm: View {
    @State private var zustand = CadSkillZustand.shared
    @State private var liste: [Cad.Entwurf] = []
    @State private var entwurf: Cad.Entwurf?
    @State private var geladenFuer: String?
    @State private var gewaehlt: Int?
    @State private var auswahl: String?
    @State private var nachricht = ""
    @State private var uebergabe: CadUebergabeArt?
    @State private var loeschenFrage = false
    @State private var fotoHinweis: String?
    /// Projekte des CAD Skills auf diesem Mac, unter den eigenen Entwürfen.
    @State private var projekte: [CadProjekt] = []
    @State private var alleProjekte = false
    /// Projekt, dessen Maß-Seite gerade startet (der erste Abgleich mit dem Handy kann einige Sekunden dauern).
    @State private var startet: String?
    @State private var projektFehler: String?
    /// Blick der 3D-Ansicht je Entwurf: Neuzeichnen baut alles neu, Drehung, Zoom, Maßanzeige und Auswahl bleiben.
    @State private var blicke = CadBlickVorrat()

    /// Geöffnetes Teil vom Handy (`DruckerHandy`), sonst nil.
    private var handyId: String? {
        guard let id = zustand.entwurfId, id.hasPrefix(DruckerHandy.vorsilbe) else { return nil }
        return String(id.dropFirst(DruckerHandy.vorsilbe.count))
    }

    var body: some View {
        ScrollView {
            Group {
                if zustand.entwurfId == nil { uebersicht }
                else if let h = handyId { HandyTeilAnsicht(id: h) { projektFehler = $0 }.id(h) }
                else if let e = entwurf, e.id == zustand.entwurfId { bearbeiten(e) }
                else if geladenFuer == zustand.entwurfId { fehlt }
                else { ProgressView().controlSize(.small).frame(maxWidth: .infinity).padding(40) }
            }
            .frame(maxWidth: 1000, alignment: .leading)
            .padding(.horizontal, 36).padding(.top, 24).padding(.bottom, 60)
            .frame(maxWidth: .infinity)
        }
        .onDrop(of: [.fileURL], isTargeted: nil) { anbieter in abgelegt(anbieter) }
        .task(id: zustand.stand) { await neuLaden() }
        .sheet(item: $uebergabe) { art in
            if let e = entwurf {
                CadUebergabeBlatt(art: art, basis: e, version: gewaehlt.flatMap { nr in e.versionen.first { $0.nr == nr } }) { neu in
                    entwurf = neu
                } schliessen: { uebergabe = nil }
            }
        }
        .alert("Entwurf löschen?", isPresented: $loeschenFrage, presenting: entwurf) { e in
            Button("Löschen", role: .destructive) {
                let id = e.id
                CadSkillZustand.shared.laeuft[id] = nil
                Task.detached { CadSpeicher.loeschen(id) }
                CadSkillStart.uebersicht()
            }
            Button("Abbrechen", role: .cancel) {}
        } message: { e in
            Text("„\(e.name)“ mit Fotos, Maßen und allen Versionen wird gelöscht. Dateien in der Ablage bleiben.")
        }
        .alert("Fotos", isPresented: Binding(get: { fotoHinweis != nil }, set: { if !$0 { fotoHinweis = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(fotoHinweis ?? "") }
        .alert("Artefakt", isPresented: Binding(get: { projektFehler != nil }, set: { if !$0 { projektFehler = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(projektFehler ?? "") }
    }

    // MARK: - Laden

    private func neuLaden() async {
        // Ausdrücklich mitgebrachte Fotos (Plus-Menü der Eingabe): ein neuer Entwurf damit.
        let start = zustand.startFotos
        if !start.isEmpty {
            zustand.startFotos = []
            let neu = await Task.detached { () -> Cad.Entwurf in
                var e = CadSpeicher.neu()
                e.fotos = start.compactMap { CadSpeicher.fotoUebernehmen(e.id, $0) }
                CadSpeicher.speichern(e)
                return e
            }.value
            CadSkillStart.zeigen(neu.id)
            return
        }
        // Erst ausstehende eigene Speicherungen abwarten: Sonst käme ein älterer Stand von der Platte zurück.
        await CadSpeicher.einreihen {}
        let id = zustand.entwurfId
        if handyId != nil { entwurf = nil; return }
        if let id {
            let neu = await Task.detached { CadSpeicher.laden(id) }.value
            if entwurf?.id != id { gewaehlt = nil; auswahl = nil; nachricht = "" }
            entwurf = neu
            geladenFuer = id
            // Was Frank gerade ansieht, ist der aktuelle Entwurf für das Gespräch („A ist 42 Millimeter“).
            if neu != nil { Task.detached { CadSitzung.setzeAktuell(id) } }
        } else {
            entwurf = nil
            liste = await Task.detached { CadSpeicher.alle() }.value
            projekte = await Task.detached { CadProjekte.alle() }.value
        }
    }

    /// Ändert den angezeigten Stand sofort und wendet dieselbe Änderung in der Schreibreihe auf den neuesten Stand der Platte an:
    /// Werte aus dem Gespräch („A ist 42 Millimeter“) oder von Astra, die der Ansicht noch fehlen, gehen so nie verloren.
    private func aendern(_ f: @escaping @Sendable (Cad.Entwurf) -> Cad.Entwurf) {
        guard let e = entwurf else { return }
        let zeit = Cad.jetztMs()
        var n = f(e)
        n.geaendert = zeit
        entwurf = n
        let id = e.id
        Task {
            let neu = try? await CadSpeicher.aendern(id) { akt in var x = f(akt); x.geaendert = zeit; return x }
            if let neu, entwurf?.id == id, entwurf?.geaendert == zeit { entwurf = neu }
        }
    }

    // MARK: - Übersicht

    private func kopf(_ titel: String, _ unter: String?, zurueck: (() -> Void)?) -> some View {
        HStack(spacing: 8) {
            if let zurueck { RundKnopf(symbol: "chevron.left", hilfe: "Zurück", groesse: 36, aktion: zurueck) }
            VStack(alignment: .leading, spacing: 2) {
                Text(titel).font(.jarvis(24, .bold)).lineLimit(1)
                if let unter { Text(unter).font(.jarvis(13)).foregroundStyle(Farbe.text2).lineLimit(2) }
            }
        }
    }

    private var fehlt: some View {
        VStack(alignment: .leading, spacing: 12) {
            kopf("Drucker-Skill", nil) { CadSkillStart.uebersicht() }
            Text("Dieser Entwurf ist nicht mehr da.").font(.jarvis(14)).foregroundStyle(Farbe.text2)
        }
    }

    private var uebersicht: some View {
        VStack(alignment: .leading, spacing: 12) {
            kopf("Drucker-Skill", "Alle Teile vom Handy und Tablet, dazu eigene Entwürfe am Mac", zurueck: nil)
            HandyTeileListe { projektFehler = $0 }
            Text("Am Mac entwerfen").font(.jarvis(18, .bold))
            Text("Fotografiere ein einfaches Teil (Kappe, Abstandshalter, Hülse, Lochplatte) aus mehreren Richtungen oder beschreibe eine Objektidee. GPT-6.3 Astra schlägt Form und Messstellen vor; " +
                 "du misst oder legst die Buchstaben-Maße in mm fest. Deine Werte sind verbindlich, Schätzungen und Vorschläge bleiben gekennzeichnet. Im Gespräch: „Mach mit dem Drucker-Skill …“, „A ist 42 Millimeter“.")
                .font(.jarvis(14)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
            KapselKnopf(symbol: "plus", titel: "Neues Teil") {
                Task { let e = await Task.detached { CadSpeicher.neu() }.value; CadSkillStart.zeigen(e.id) }
            }
            ForEach(liste, id: \.id) { e in
                let pr = Cad.pruefen(e)
                let stand = e.bauplan == nil ? "\(e.fotos.count) Foto(s), noch nicht ausgewertet"
                    : !pr.widersprueche.isEmpty ? "Widerspruch in den Maßen"
                    : pr.exportbereit ? "Alle Maße gemessen · \(e.versionen.count) Version(en)"
                    : "Noch zu messen: " + pr.ungemessen.joined(separator: ", ")
                Button { CadSkillStart.zeigen(e.id) } label: {
                    GlasKarte(ecke: 18, abstand: 12) {
                        HStack(spacing: 12) {
                            CadFotoKachel(datei: e.fotos.first.map { CadSpeicher.foto(e.id, $0) }, groesse: 64)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(e.name).font(.jarvis(17, .semibold)).foregroundStyle(Farbe.text)
                                Text(stand).font(.jarvis(13)).foregroundStyle(pr.exportbereit ? Farbe.gruen : Farbe.text2)
                                Text(Self.zeit(e.geaendert)).font(.jarvis(12)).foregroundStyle(Farbe.text3)
                            }
                            Spacer()
                            if zustand.laeuft[e.id] != nil { Text("läuft …").font(.jarvis(12)).foregroundStyle(Farbe.haupt) }
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            // Projekte, die schon oben bei den Teilen vom Handy stehen, nicht doppelt zeigen.
            // Ohne Modell am Handy (etwa über 40 MB) hat das Teil oben keinen Knopf: Dann bleibt das Projekt hier zum Öffnen.
            let oben = Set(DruckerHandy.shared.teile.filter(\.modell).map(\.id))
            let eigene = projekte.filter { !oben.contains($0.druckerId) }
            if !eigene.isEmpty {
                Text("Nur auf diesem Rechner").font(.jarvis(18, .bold))
                Text("Klick öffnet die Maß-Seite im Browser: Modell ansehen, Maße eintragen, an PrusaSlicer senden. Sie gleicht sich mit dem Drucker-Skill im Handy ab.")
                    .font(.jarvis(13)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true)
                ForEach(alleProjekte ? eigene : Array(eigene.prefix(12))) { projektZeile($0) }
                if !alleProjekte && eigene.count > 12 {
                    KapselKnopf(symbol: "chevron.down", titel: "Alle \(eigene.count) zeigen") { alleProjekte = true }
                }
            }
        }
    }

    private func projektZeile(_ p: CadProjekt) -> some View {
        Button {
            guard startet == nil else { return }
            startet = p.id
            Task {
                let grund = await CadProjekte.seiteOeffnen(p)
                startet = nil
                projektFehler = grund
            }
        } label: {
            GlasKarte(ecke: 18, abstand: 12) {
                HStack(spacing: 12) {
                    CadProjektKachel(projekt: p, groesse: 64)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(p.name).font(.jarvis(17, .semibold)).foregroundStyle(Farbe.text)
                        Text(p.material.isEmpty ? "Druckeinstellungen noch nicht gewählt" : p.material).font(.jarvis(13)).foregroundStyle(Farbe.text2)
                        Text(Self.zeit(Int64(p.geaendert.timeIntervalSince1970 * 1000))).font(.jarvis(12)).foregroundStyle(Farbe.text3)
                    }
                    Spacer()
                    if startet == p.id { Text("wird geöffnet …").font(.jarvis(12)).foregroundStyle(Farbe.haupt) }
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    static func zeit(_ ms: Int64) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "de_DE"); f.dateFormat = "dd.MM.yyyy HH:mm"
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }

    // MARK: - Bearbeiten

    private func abschnitt<I: View>(_ titel: String, @ViewBuilder _ inhalt: () -> I) -> some View {
        GlasKarte(ecke: 18, abstand: 14) {
            VStack(alignment: .leading, spacing: 8) {
                Text(titel).font(.jarvis(16, .bold))
                inhalt()
            }
        }
    }

    @ViewBuilder private func bearbeiten(_ basis: Cad.Entwurf) -> some View {
        let version = gewaehlt.flatMap { nr in basis.versionen.first { $0.nr == nr } }
        let angezeigt = version.map { basis.mitVersion($0) } ?? basis
        let bearbeitbar = version == nil
        let pruefung = Cad.pruefen(angezeigt)
        let geo = Cad.geometrie(angezeigt)
        let ansichten = geo.map { Cad.ansichten($0) } ?? []
        VStack(alignment: .leading, spacing: 14) {
            kopf(basis.name, "Drucker-Skill · " + (basis.ausIdee ? "Entwurf aus Idee · " : "") + "Maße in mm") { CadSkillStart.uebersicht() }
            if bearbeitbar { CadNameFeld(name: basis.name) { neu in if let e = entwurf, neu != e.name { let name = String(neu.prefix(60)); aendern { var x = $0; x.name = name; return x } } }.id(basis.id) }
            fotoAbschnitt(basis, bearbeitbar)
            if bearbeitbar { astraAbschnitt(basis) }
            if !basis.versionen.isEmpty || basis.bauplan != nil { versionAbschnitt(basis, version) }
            if angezeigt.bauplan != nil { pruefAbschnitt(angezeigt, pruefung) }
            if !ansichten.isEmpty {
                Text("Ansichten – Buchstaben anklicken, um das Maß zu wählen").font(.jarvis(13)).foregroundStyle(Farbe.text2)
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(Array(ansichten.enumerated()), id: \.offset) { _, a in
                        CadAnsichtBild(ansicht: a, entwurf: angezeigt, auswahl: auswahl) { auswahl = $0 }.frame(height: 340)
                    }
                }
            }
            if angezeigt.bauplan != nil { masseAbschnitt(angezeigt, bearbeitbar) }
            if let geo {
                abschnitt("3D-Ansicht") {
                    CadSkill3D(entwurf: angezeigt, geo: geo, blick: blicke.blick(basis.id)).frame(height: 460)
                    Text(hinweis3D(angezeigt, pruefung)).font(.jarvis(12)).foregroundStyle(Farbe.text3).fixedSize(horizontal: false, vertical: true)
                }
            }
            if angezeigt.bauplan != nil {
                abschnitt("Übergabe und Export") {
                    Text(version.map { "Gilt für Version \($0.nr)." } ?? "Der Arbeitsstand wird dabei als Version gesichert (falls geändert); übergeben wird genau diese Version.")
                        .font(.jarvis(13)).foregroundStyle(Farbe.text2)
                    HStack(spacing: 8) {
                        KapselKnopf(symbol: "chevron.left.forwardslash.chevron.right", titel: "An JARVIS-Programmierer", hervorgehoben: true) { uebergabe = .programmierer }
                        KapselKnopf(symbol: "square.stack.3d.up.fill", titel: "In CAD öffnen / an CAD übergeben") { uebergabe = .cad }
                        KapselKnopf(symbol: "square.and.arrow.down", titel: "Exportieren (Ablage)") { uebergabe = .export }
                    }
                }
            }
            KapselKnopf(symbol: "trash", titel: "Entwurf löschen") { loeschenFrage = true }
        }
    }

    private func hinweis3D(_ e: Cad.Entwurf, _ p: Cad.Pruefung) -> String {
        var freiform = false
        if case .freiform = e.bauplan { freiform = true }
        return "Ziehen dreht frei in alle Richtungen, Scrollrad, Pinch oder Plus/Minus zoomen, Pfeiltasten und Steuerkreuz drehen in 15°-Schritten." +
            (freiform ? " „Draht“ zeigt die Rundungen als Linien, „1:1“ die echte Größe." : " Loch, Bohrung oder Außenstufe anklicken, um sie für eine Passprobe zu wählen.") +
            (!p.fehlend.isEmpty ? " Schematisch: Platzhalter für " + p.fehlend.joined(separator: ", ") + "."
             : !p.ungemessen.isEmpty ? " Mit Schätzungen für " + p.ungemessen.joined(separator: ", ") + "." : "")
    }

    private func fotoAbschnitt(_ basis: Cad.Entwurf, _ bearbeitbar: Bool) -> some View {
        abschnitt("Fotos (\(basis.fotos.count))") {
            if !basis.fotos.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(basis.fotos, id: \.self) { n in
                            ZStack(alignment: .topTrailing) {
                                CadFotoKachel(datei: CadSpeicher.foto(basis.id, n), groesse: 96)
                                if bearbeitbar {
                                    Button {
                                        aendern { var x = $0; x.fotos.removeAll { $0 == n }; return x }
                                        let datei = CadSpeicher.foto(basis.id, n)
                                        Task.detached { try? FileManager.default.removeItem(at: datei) }
                                    } label: {
                                        Image(systemName: "xmark").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                                            .frame(width: 26, height: 26).background(Circle().fill(Color.black.opacity(0.66)))
                                    }
                                    .buttonStyle(.plain).padding(4).help("Foto entfernen")
                                }
                            }
                        }
                    }
                }
            }
            if bearbeitbar {
                HStack(spacing: 8) {
                    KapselKnopf(symbol: "photo", titel: "Fotos auswählen …") { fotosWaehlen() }
                    KapselKnopf(symbol: "camera.viewfinder", titel: "Bildschirmfoto") {
                        Task { if let b = await Self.bildschirmfoto() { await fotosHinzufuegen([b]) } }
                    }
                }
            }
            Text("Mehrere Blickwinkel: schräg von oben, seitlich, von unten. Ein Lineal oder eine Münze daneben hilft beim Schätzen. Fotos lassen sich auch hierher ziehen.")
                .font(.jarvis(12)).foregroundStyle(Farbe.text3).fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private func astraAbschnitt(_ basis: Cad.Entwurf) -> some View {
        abschnitt("Auswertung mit GPT-6.3 Astra") {
            if let start = zustand.laeuft[basis.id] {
                TimelineView(.periodic(from: .now, by: 1)) { kontext in
                    Text((basis.fotos.isEmpty ? "Astra entwirft das Teil … " : "Astra wertet \(basis.fotos.count) Foto(s) aus … ") + "\(Int(kontext.date.timeIntervalSince(start))) s")
                        .font(.jarvis(14))
                }
            } else {
                let platz = !basis.fragen.isEmpty ? "Antwort auf Astras Fragen"
                    : basis.fotos.isEmpty && basis.bauplan == nil ? "Objektidee beschreiben (ohne Fotos) …" : "Optional: Hinweis an Astra"
                TextField(platz, text: $nachricht, axis: .vertical)
                    .textFieldStyle(.plain).font(.jarvis(14)).lineLimit(2...8)
                    .padding(.horizontal, 14).padding(.vertical, 10)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.glas(0.06)))
                let titel = basis.bauplan == nil ? (basis.fotos.isEmpty ? "Entwurf mit Astra beginnen" : "Fotos mit Astra auswerten") : "Erneut mit Astra auswerten"
                KapselKnopf(symbol: "sparkles", titel: titel, hervorgehoben: true) { astraStarten(basis) }
                if basis.fotos.isEmpty && basis.idee.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text("Fotos hinzufügen oder die Objektidee beschreiben.").font(.jarvis(12)).foregroundStyle(Farbe.text3)
                }
            }
            if let f = zustand.fehler[basis.id] { Text(f).font(.jarvis(13)).foregroundStyle(Farbe.rot) }
            if !basis.erkannt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { Text(basis.erkannt).font(.jarvis(14)).fixedSize(horizontal: false, vertical: true) }
            if !basis.nichtAbbildbar.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text("Nicht abbildbar: " + basis.nichtAbbildbar).font(.jarvis(14)).foregroundStyle(Farbe.rot).fixedSize(horizontal: false, vertical: true)
            }
            ForEach(Array(basis.fragen.enumerated()), id: \.offset) { _, q in
                Text((q.art == "foto" ? "📷 " : q.art == "mass" ? "📏 " : "❓ ") + q.text).font(.jarvis(14)).foregroundStyle(Farbe.warnung).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func versionAbschnitt(_ basis: Cad.Entwurf, _ version: Cad.CadVersion?) -> some View {
        let gleich = basis.letzteVersionGleich()
        return abschnitt("Version") {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    CadChip(text: gleich.map { "Arbeitsstand (= V\($0.nr))" } ?? "Arbeitsstand", aktiv: gewaehlt == nil) { gewaehlt = nil }
                    ForEach(basis.versionen.reversed(), id: \.nr) { v in CadChip(text: "V\(v.nr)", aktiv: gewaehlt == v.nr) { gewaehlt = v.nr } }
                }
            }
            if let version {
                Text("Version \(version.nr) vom \(Self.zeit(version.zeit)) (\(version.anlass)) – nur ansehen. Übergabe und Export nehmen genau diese Version.")
                    .font(.jarvis(13)).foregroundStyle(Farbe.text2)
                KapselKnopf(symbol: "arrow.uturn.backward", titel: "Als Arbeitsstand übernehmen") {
                    // Der bisherige Arbeitsstand geht nicht verloren: vorher als Version sichern, falls er sich unterscheidet.
                    guard entwurf != nil else { return }
                    gewaehlt = nil
                    aendern { akt in
                        var gesichert = akt.versionSichern("vor Rückgriff auf V\(version.nr)").entwurf
                        gesichert.bauplan = version.bauplan; gesichert.masse = version.masse; gesichert.annahmen = version.annahmen
                        return gesichert
                    }
                }
            } else if basis.bauplan != nil && gleich == nil {
                KapselKnopf(symbol: "square.and.arrow.down", titel: "Als Version sichern") {
                    aendern { $0.versionSichern("von Hand gesichert").entwurf }
                }
            }
        }
    }

    private func pruefAbschnitt(_ e: Cad.Entwurf, _ p: Cad.Pruefung) -> some View {
        abschnitt("Prüfung") {
            ForEach(Array(p.widersprueche.enumerated()), id: \.offset) { _, w in Text("⚠ " + w.text).font(.jarvis(14)).foregroundStyle(Farbe.rot).fixedSize(horizontal: false, vertical: true) }
            if case .freiform = e.bauplan { Text(Cad.FREIFORM_HINWEIS).font(.jarvis(13)).foregroundStyle(Farbe.warnung).fixedSize(horizontal: false, vertical: true) }
            if !p.ungemessen.isEmpty {
                Text((e.ausIdee ? "Noch festzulegen: " : "Noch zu messen: ") + p.ungemessen.joined(separator: ", ") + ". STEP, 3MF und STL gibt es erst, wenn alle feststehen.")
                    .font(.jarvis(14)).foregroundStyle(Farbe.warnung).fixedSize(horizontal: false, vertical: true)
            }
            if !p.fehlend.isEmpty {
                Text("Ohne Wert (Vorschau mit Platzhalter \(Cad.mm(Cad.PLATZHALTER)) mm): " + p.fehlend.joined(separator: ", ")).font(.jarvis(13)).foregroundStyle(Farbe.rot)
            }
            if p.exportbereit { Text(e.ausIdee ? "Alle Maße festgelegt und widerspruchsfrei." : "Alle Maße gemessen und widerspruchsfrei.").font(.jarvis(14)).foregroundStyle(Farbe.gruen) }
            ForEach(Array(e.annahmen.enumerated()), id: \.offset) { _, an in Text("Annahme: " + an).font(.jarvis(13)).foregroundStyle(Farbe.text2).fixedSize(horizontal: false, vertical: true) }
        }
    }

    private func masseAbschnitt(_ e: Cad.Entwurf, _ bearbeitbar: Bool) -> some View {
        let benutzt = e.benutzt
        return abschnitt("Maße (mm)") {
            ForEach(e.masse.filter { benutzt.contains($0.buchstabe) }, id: \.buchstabe) { m in
                CadMassZeile(mass: m, wertWort: e.wertWort(m), gewaehlt: auswahl == m.buchstabe, bearbeitbar: bearbeitbar) { wert in
                    guard let akt = entwurf, akt.mass(m.buchstabe)?.wert != wert else { return }
                    auswahl = m.buchstabe
                    let b = m.buchstabe
                    aendern { e in var a = e; a.masse = a.masse.map { x in var y = x; if y.buchstabe == b { y.wert = wert }; return y }; return a }
                } waehlen: { auswahl = m.buchstabe }
                .id("\(e.id)-\(m.buchstabe)-\(m.wert.map { Cad.mm($0) } ?? "")")
            }
            ForEach(e.masse.filter { !benutzt.contains($0.buchstabe) }, id: \.buchstabe) { m in
                Text("\(m.buchstabe) (\(m.name)): \(m.wert.map { Cad.mm($0) + " mm" } ?? "-") – im aktuellen Bauplan nicht mehr verwendet").font(.jarvis(12)).foregroundStyle(Farbe.text3)
            }
        }
    }

    // MARK: - Aktionen

    private func astraStarten(_ basis: Cad.Entwurf) {
        // Entwerfen im Drucker-Skill nur mit GPT-6.3 Astra: Modellwahl umstellen (Hinweis im Chat); ohne ChatGPT-Anmeldung nichts starten.
        Task {
            let text = nachricht.trimmingCharacters(in: .whitespacesAndNewlines)
            if basis.fotos.isEmpty && basis.idee.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && text.isEmpty { return }
            guard await AppSteuerung.shared.astraFuerCad() else { return }
            nachricht = ""
            let id = basis.id
            // Ohne Fotos begonnen: Die erste Beschreibung ist die Objektidee, alle Zahlen bleiben Vorschläge.
            if var e = entwurf, e.fotos.isEmpty, e.idee.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !text.isEmpty {
                e.ausIdee = true; e.idee = text; e.geaendert = Cad.jetztMs()
                entwurf = e
                let kopie = e
                await CadSpeicher.einreihen { CadSpeicher.speichern(kopie) }
            }
            let lauf = CadAuswertung.starten(id, text)
            let (_, fehler) = await lauf.value
            // Scheitert die Auswertung, kommt Franks Text ins Feld zurück (sonst wäre seine Antwort verloren).
            if fehler != nil && nachricht.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && zustand.entwurfId == id { nachricht = text }
        }
    }

    private func fotosWaehlen() {
        let p = NSOpenPanel()
        p.allowsMultipleSelection = true
        p.allowedContentTypes = [.image]
        guard p.runModal() == .OK else { return }
        let urls = p.urls
        Task { await fotosHinzufuegen(urls.compactMap { try? Data(contentsOf: $0) }, versucht: urls.count) }
    }

    private func fotosHinzufuegen(_ daten: [Data], versucht: Int? = nil) async {
        guard let id = entwurf?.id else { return }
        let namen = await Task.detached { daten.compactMap { CadSpeicher.fotoUebernehmen(id, $0) } }.value
        let neu = try? await CadSpeicher.aendern(id) { akt in var n = akt; n.fotos += namen; n.geaendert = Cad.jetztMs(); return n }
        guard let neu, zustand.entwurfId == id else { return }
        entwurf = neu
        if namen.count < (versucht ?? daten.count) { fotoHinweis = "Nicht jedes Foto ließ sich übernehmen." }
    }

    /// Solange ein Entwurf offen ist (Arbeitsstand), gehen gezogene Fotos in den Entwurf.
    private func abgelegt(_ anbieter: [NSItemProvider]) -> Bool {
        guard entwurf != nil, gewaehlt == nil, !anbieter.isEmpty else { return false }
        Task {
            var daten: [Data] = []
            for a in anbieter {
                if let url = await Self.dateiURL(a), let d = try? Data(contentsOf: url) { daten.append(d) }
            }
            await fotosHinzufuegen(daten, versucht: anbieter.count)
        }
        return true
    }

    private static func dateiURL(_ a: NSItemProvider) async -> URL? {
        await withCheckedContinuation { c in
            _ = a.loadObject(ofClass: URL.self) { url, _ in c.resume(returning: url) }
        }
    }

    private static func bildschirmfoto() async -> Data? {
        let datei = Pfade.temp.appendingPathComponent("cad-foto-\(UUID().uuidString).jpg")
        defer { try? FileManager.default.removeItem(at: datei) }
        _ = await Shell.zsh("screencapture -x -m -t jpg '\(datei.path)'", sekunden: 20)
        return try? Data(contentsOf: datei)
    }
}

/// Blick der 3D-Ansicht je Entwurf (bleibt über Neuzeichnen und Versionswechsel).
@MainActor final class CadBlickVorrat {
    private var blicke: [String: Cad.Blick] = [:]
    func blick(_ id: String) -> Cad.Blick {
        if let b = blicke[id] { return b }
        let b = Cad.Blick()
        blicke[id] = b
        return b
    }
}

enum CadUebergabeArt: String, Identifiable {
    case programmierer, cad, export
    var id: String { rawValue }
    var titel: String {
        switch self {
        case .programmierer: return "An JARVIS-Programmierer"
        case .cad: return "In CAD öffnen / an CAD übergeben"
        case .export: return "Exportieren"
        }
    }
}

// MARK: - Bausteine

struct CadFotoKachel: View {
    let datei: URL?
    let groesse: CGFloat
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 12).fill(Farbe.glas(0.08))
            if let datei, let bild = NSImage(contentsOf: datei) {
                Image(nsImage: bild).resizable().scaledToFill()
            } else {
                Image(systemName: "square.stack.3d.up.fill").font(.system(size: groesse / 3)).foregroundStyle(Farbe.text3)
            }
        }
        .frame(width: groesse, height: groesse)
        .clipShape(RoundedRectangle(cornerRadius: 12))
    }
}

/// Vorschaubild eines Projekts vom CAD Skill; gelesen neben der Oberfläche und nur, wenn es neu ist.
struct CadProjektKachel: View {
    let projekt: CadProjekt
    let groesse: CGFloat
    @State private var bild: CGImage?
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 12).fill(Farbe.glas(0.08))
            if let bild { Image(decorative: bild, scale: 2).resizable().scaledToFill() }
            else { Image(systemName: "square.stack.3d.up.fill").font(.system(size: groesse / 3)).foregroundStyle(Farbe.text3) }
        }
        .frame(width: groesse, height: groesse)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .task(id: projekt.bildStand) {
            let p = projekt, h = Int(groesse * 2)
            bild = await Task.detached(priority: .utility) { p.bild(h) }.value
        }
    }
}

struct CadChip: View {
    let text: String
    let aktiv: Bool
    let aktion: () -> Void
    var body: some View {
        Button(action: aktion) {
            Text(text).font(.jarvis(14, .semibold)).foregroundStyle(aktiv ? Color.black : Farbe.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(aktiv ? AnyShapeStyle(Farbe.haupt) : AnyShapeStyle(Farbe.glas(0.08))))
        }
        .buttonStyle(.plain)
    }
}

/// Name des Teils: speichert beim Tippen (ohne Neuzeichnen der ganzen Ansicht bei jedem Zeichen).
struct CadNameFeld: View {
    @State var name: String
    let geaendert: (String) -> Void
    var body: some View {
        TextField("Name des Teils", text: $name)
            .textFieldStyle(.plain).font(.jarvis(15))
            .padding(.horizontal, 14).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.glas(0.06)))
            .onChange(of: name) { _, n in geaendert(n) }
    }
}

struct CadMassZeile: View {
    let mass: Cad.Mass
    let wertWort: String
    let gewaehlt: Bool
    let bearbeitbar: Bool
    /// Neuer Wert (nil = leer); nur bei gültiger Eingabe.
    let uebernehmen: (Double?) -> Void
    let waehlen: () -> Void
    @State private var text = ""
    @FocusState private var fokus: Bool

    private static func farbe(_ s: Cad.MassStatus) -> Color { CadZeichnungsFarbe.farbe(Cad.ZeichnungMaler.farbe(s)) }

    var body: some View {
        let m = mass
        let farbe = Self.farbe(m.status)
        let stand: String = {
            switch m.status {
            case .gemessen:
                return wertWort + (m.schaetzung.flatMap { s in m.festgelegt ? nil : " · " + (m.schaetzart == .vorschlag ? "Vorschlag" : "Foto-Schätzung") + " ≈ \(Cad.mm(s))" } ?? "")
            case .geschaetzt:
                return "≈ \(Cad.mm(m.schaetzung!)) mm, \(m.schaetzart.titel), nicht gemessen – " + (m.schaetzart == .vorschlag ? "bitte festlegen" : "bitte messen")
            case .fehlt:
                return "offen – bitte " + (wertWort == "festgelegt" ? "festlegen" : "messen")
            }
        }()
        HStack(spacing: 10) {
            Text(m.buchstabe).font(.system(size: 18, weight: .bold)).foregroundStyle(.white)
                .frame(width: 40, height: 40)
                .background(Circle().fill(gewaehlt ? CadZeichnungsFarbe.farbe(Cad.ZeichnungMaler.AUSWAHL) : farbe))
            VStack(alignment: .leading, spacing: 1) {
                Text(m.name).font(.jarvis(15, .semibold))
                if !m.messhinweis.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { Text(m.messhinweis).font(.jarvis(12)).foregroundStyle(Farbe.text2) }
                Text(stand).font(.jarvis(12)).foregroundStyle(farbe)
            }
            Spacer()
            if bearbeitbar {
                let ungueltig = !text.trimmingCharacters(in: .whitespaces).isEmpty && !((Cad.mmLesen(text) ?? 0) > 0)
                TextField("mm", text: $text)
                    .textFieldStyle(.plain).font(.jarvis(15)).frame(width: 76)
                    .padding(.horizontal, 10).padding(.vertical, 6)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.glas(0.06)))
                    .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(ungueltig ? Farbe.rot : Color.clear))
                    .focused($fokus)
                    .onSubmit(speichern)
                    .onChange(of: fokus) { _, an in if !an { speichern() } }
            } else {
                Text(m.wert.map { Cad.mm($0) } ?? m.schaetzung.map { "≈" + Cad.mm($0) } ?? "?").font(.system(size: 16, weight: .bold)).foregroundStyle(farbe)
            }
        }
        .padding(6)
        .background(RoundedRectangle(cornerRadius: 12).fill(gewaehlt ? Color(red: 0.75, green: 0.15, blue: 0.83).opacity(0.2) : Color.clear))
        .contentShape(Rectangle())
        .onTapGesture { if !gewaehlt { waehlen() } }
        .onAppear { text = m.wert.map { Cad.mm($0) } ?? "" }
    }

    private func speichern() {
        let s = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let wert = s.isEmpty ? nil : Cad.mmLesen(s)
        if !s.isEmpty && !((wert ?? 0) > 0) { return }
        uebernehmen(wert)
    }
}

/// ARGB des ZeichnungMalers als SwiftUI-Farbe.
enum CadZeichnungsFarbe {
    static func farbe(_ argb: UInt32) -> Color {
        Color(.sRGB, red: Double((argb >> 16) & 0xFF) / 255, green: Double((argb >> 8) & 0xFF) / 255, blue: Double(argb & 0xFF) / 255,
              opacity: Double((argb >> 24) & 0xFF) / 255)
    }
}

/// Zeichenfläche des ZeichnungMalers auf einem SwiftUI-Canvas (Bildschirm). Textbreiten wie beim Messen für die Klickflächen.
final class CadCanvasFlaeche: CadZeichenflaeche {
    private let ctx: GraphicsContext?

    init(_ ctx: GraphicsContext?) { self.ctx = ctx }

    private static func schrift(_ groesse: Double, _ fett: Bool) -> NSFont { .systemFont(ofSize: groesse, weight: fett ? .bold : .regular) }

    func linie(_ x1: Double, _ y1: Double, _ x2: Double, _ y2: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?) {
        guard let ctx else { return }
        var p = Path(); p.move(to: CGPoint(x: x1, y: y1)); p.addLine(to: CGPoint(x: x2, y: y2))
        ctx.stroke(p, with: .color(CadZeichnungsFarbe.farbe(farbe)), style: StrokeStyle(lineWidth: breite, lineCap: .round, dash: (strich ?? []).map { CGFloat($0) }))
    }

    func kreis(_ cx: Double, _ cy: Double, _ r: Double, _ farbe: UInt32, _ breite: Double, _ strich: [Double]?) {
        guard let ctx else { return }
        let p = Path(ellipseIn: CGRect(x: cx - r, y: cy - r, width: 2 * r, height: 2 * r))
        ctx.stroke(p, with: .color(CadZeichnungsFarbe.farbe(farbe)), style: StrokeStyle(lineWidth: breite, dash: (strich ?? []).map { CGFloat($0) }))
    }

    func schraffur(_ punkte: [SIMD2<Double>], _ farbe: UInt32, _ abstand: Double) {
        guard let ctx, punkte.count >= 3, abstand > 0 else { return }
        var umriss = Path()
        umriss.move(to: CGPoint(x: punkte[0].x, y: punkte[0].y))
        for q in punkte.dropFirst() { umriss.addLine(to: CGPoint(x: q.x, y: q.y)) }
        umriss.closeSubpath()
        let minX = punkte.map(\.x).min()!, maxX = punkte.map(\.x).max()!, minY = punkte.map(\.y).min()!, maxY = punkte.map(\.y).max()!
        ctx.drawLayer { c in
            c.clip(to: umriss)
            var linien = Path()
            var x = minX - (maxY - minY)
            while x < maxX {
                linien.move(to: CGPoint(x: x, y: maxY)); linien.addLine(to: CGPoint(x: x + (maxY - minY), y: minY))
                x += abstand
            }
            c.stroke(linien, with: .color(CadZeichnungsFarbe.farbe(farbe)), lineWidth: max(0.8, abstand / 8))
        }
    }

    func flaeche(_ x: Double, _ y: Double, _ w: Double, _ h: Double, _ farbe: UInt32) {
        ctx?.fill(Path(CGRect(x: x, y: y, width: w, height: h)), with: .color(CadZeichnungsFarbe.farbe(farbe)))
    }

    func text(_ x: Double, _ y: Double, _ text: String, _ groesse: Double, _ fett: Bool, _ farbe: UInt32) {
        guard let ctx else { return }
        let f = Self.schrift(groesse, fett)
        // y ist die Grundlinie: Die Unterkante des Textkastens liegt um die Unterlänge darunter.
        ctx.draw(Text(text).font(Font(f)).foregroundColor(CadZeichnungsFarbe.farbe(farbe)), at: CGPoint(x: x, y: y - f.descender), anchor: .bottomLeading)
    }

    func textBreite(_ text: String, _ groesse: Double, _ fett: Bool) -> Double {
        Double((text as NSString).size(withAttributes: [.font: Self.schrift(groesse, fett)]).width)
    }
}

/// Eine bemaßte Ansicht; ein Klick auf einen Maßbuchstaben wählt das Maß.
struct CadAnsichtBild: View {
    let ansicht: Cad.Ansicht
    let entwurf: Cad.Entwurf
    let auswahl: String?
    let waehlen: (String) -> Void

    var body: some View {
        GeometryReader { g in
            Canvas { ctx, groesse in
                Cad.ZeichnungMaler.male(ansicht, entwurf, CadCanvasFlaeche(ctx), 0, 0, groesse.width, groesse.height, 0.95, auswahl: auswahl)
            }
            .contentShape(Rectangle())
            .onTapGesture(coordinateSpace: .local) { p in
                // Dieselbe Rechnung ohne Zeichnen liefert die Flächen der Buchstaben.
                let treffer = Cad.ZeichnungMaler.male(ansicht, entwurf, CadCanvasFlaeche(nil), 0, 0, g.size.width, g.size.height, 0.95, auswahl: auswahl)
                if let t = treffer.first(where: { p.x >= $0.x && p.x <= $0.x + $0.w && p.y >= $0.y && p.y <= $0.y + $0.h }) { waehlen(t.buchstabe) }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .help(ansicht.titel + ", Maße " + ansicht.masse.map { Cad.ZeichnungMaler.beschriftung(entwurf, $0.buchstabe, $0.durchmesser).text }.joined(separator: ", "))
    }
}

/// Die 3D-Ansicht des Drucker-Skills: dieselbe SceneKit-Ansicht wie das CAD-Fenster der Ablage (Maße, 1:1, Draht, Passprobe, Vollbild).
struct CadSkill3D: View {
    let entwurf: Cad.Entwurf
    let geo: Cad.Geometrie
    @ObservedObject var blick: Cad.Blick
    @State private var daten: CadDaten?
    @State private var vollbild = CadVollbild()

    /// Ändert sich die Geometrie (Maß, Version, Bauplan), wird das Netz neu gebaut.
    private var schluessel: String {
        Cad.jsonText(geo.plan.json()) + "|" + geo.werte.sorted { $0.key < $1.key }.map { "\($0.key)=\($0.value)" }.joined(separator: ",")
    }

    var body: some View {
        Group {
            if blick.vollbild {
                VStack(spacing: 10) {
                    Image(systemName: "arrow.up.left.and.arrow.down.right").font(.system(size: 26)).foregroundStyle(Farbe.text3)
                    Text("Die 3D-Ansicht ist im Vollbild geöffnet.").font(.jarvis(14)).foregroundStyle(Farbe.text2)
                    KapselKnopf(symbol: "arrow.down.right.and.arrow.up.left", titel: "Vollbild verlassen") { blick.vollbild = false }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RoundedRectangle(cornerRadius: 14).fill(Farbe.glas(0.04)))
            } else {
                CadModell3D(entwurf: entwurf, geo: geo, daten: daten, blick: blick)
            }
        }
        .task(id: schluessel) {
            let g = geo
            daten = await Task.detached(priority: .userInitiated) { CadDaten(g) }.value
        }
        .onChange(of: blick.vollbild) { _, an in
            if an && daten == nil { blick.vollbild = false; return }
            if an {
                vollbild.oeffnen(CadModell3D(entwurf: entwurf, geo: geo, daten: daten, blick: blick, imVollbild: true).padding(10).background(Farbe.grund2),
                                 blick: blick, titel: "Drucker-Skill: \(entwurf.name)")
            } else { vollbild.schliessen() }
        }
        .onDisappear { vollbild.schliessen() }
    }
}

/// Übergabe genau einer Version: Der Arbeitsstand wird bei Bedarf als Version gesichert, das Paket entsteht nur aus dieser Version.
/// Referenzfotos gehen nur mit, wenn Frank sie hier ausdrücklich auswählt.
struct CadUebergabeBlatt: View {
    let art: CadUebergabeArt
    let basis: Cad.Entwurf
    let version: Cad.CadVersion?
    let aktualisiert: (Cad.Entwurf) -> Void
    let schliessen: () -> Void
    @State private var gewaehlteFotos = Set<String>()
    @State private var paket: CadPaket?
    @State private var arbeitet = false
    @State private var meldung: (text: String, fehler: Bool)?

    var body: some View {
        let versionNr = version?.nr ?? (basis.letzteVersionGleich()?.nr ?? ((basis.versionen.map(\.nr).max() ?? 0) + 1))
        let pr = Cad.pruefen(version.map { basis.mitVersion($0) } ?? basis)
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text(art.titel).font(.jarvis(20, .bold))
                Text("Version \(versionNr): bemaßte Ansichten (PDF, SVG), Buchstaben-Maßtabelle in mm, parametrische Quelle (JSON, OpenSCAD) und – wenn alle Maße gemessen sind – STEP, 3MF und STL.")
                    .font(.jarvis(14)).fixedSize(horizontal: false, vertical: true)
                if !pr.exportbereit {
                    let offen = Cad.eindeutig(pr.ungemessen + pr.widersprueche.flatMap(\.buchstaben))
                    Text("Noch nicht alle Maße gemessen oder widerspruchsfrei (\(offen.joined(separator: ", "))): Es gehen nur Zeichnung, Maßtabelle und Quelle mit; offene und geschätzte Maße sind darin gekennzeichnet.")
                        .font(.jarvis(13)).foregroundStyle(Farbe.warnung).fixedSize(horizontal: false, vertical: true)
                }
                if art != .export || !basis.fotos.isEmpty {
                    Text("Referenzfotos mitgeben (nur ausgewählte):").font(.jarvis(14, .semibold))
                    if basis.fotos.isEmpty { Text("Keine Fotos im Entwurf.").font(.jarvis(13)).foregroundStyle(Farbe.text2) }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            ForEach(basis.fotos, id: \.self) { n in
                                VStack(spacing: 4) {
                                    CadFotoKachel(datei: CadSpeicher.foto(basis.id, n), groesse: 64)
                                    Toggle("", isOn: Binding(get: { gewaehlteFotos.contains(n) }, set: { if $0 { gewaehlteFotos.insert(n) } else { gewaehlteFotos.remove(n) } }))
                                        .labelsHidden().toggleStyle(.checkbox)
                                }
                            }
                        }
                    }
                }
                if let meldung { Text(meldung.text).font(.jarvis(14)).foregroundStyle(meldung.fehler ? Farbe.rot : Farbe.gruen).fixedSize(horizontal: false, vertical: true) }
                VStack(alignment: .leading, spacing: 8) {
                    switch art {
                    case .programmierer:
                        KapselKnopf(symbol: "chevron.left.forwardslash.chevron.right", titel: "Als Programmierauftrag vorbereiten", hervorgehoben: true) {
                            mitPaket { p, fotos in
                                // Am Mac gibt es keine Dateianhänge an den Programmierer: erst in die Ablage, dann der Auftrag mit Titel und Ordner.
                                let ablage = try await CadExport.inAblage(p, fotos)
                                AppSteuerung.shared.cadAnProgrammierer(CadExport.programmiererAuftrag(p, fotos.count, ablage))
                                schliessen()
                            }
                        }
                    case .cad:
                        KapselKnopf(symbol: "square.stack.3d.up.fill", titel: "In CAD-Programm öffnen (STEP)", hervorgehoben: true) {
                            mitPaket { p, _ in
                                if !p.cadDateien { meldung = ("Keine CAD-Datei: Erst alle Maße messen. Zeichnung und Maßtabelle kannst du exportieren.", true) }
                                else if !CadExport.inCadOeffnen(p) { meldung = ("Kein Programm auf diesem Mac kennt STEP oder 3MF. Nimm „Im Finder zeigen“ oder „Exportieren“: Die Dateien landen in der Ablage und damit auch auf Handy und Windows.", true) }
                                else { meldung = ("An das CAD-Programm übergeben (Version \(p.version.nr)). Gedruckt wird nichts automatisch.", false) }
                            }
                        }
                        KapselKnopf(symbol: "folder", titel: "Im Finder zeigen") {
                            mitPaket { p, _ in CadExport.ordnerZeigen(p); meldung = ("Ordner von Version \(p.version.nr) geöffnet.", false) }
                        }
                        KapselKnopf(symbol: "square.and.arrow.down", titel: "Stattdessen exportieren") {
                            mitPaket { p, fotos in meldung = ("In der Ablage unter „\(try await CadExport.inAblage(p, fotos))“.", false) }
                        }
                    case .export:
                        KapselKnopf(symbol: "square.and.arrow.down", titel: "In die Ablage (auch Handy und Windows)", hervorgehoben: true) {
                            mitPaket { p, fotos in
                                let titel = try await CadExport.inAblage(p, fotos)
                                meldung = ("In der Ablage unter „\(titel)“ (\(p.dateien.count + fotos.count) Dateien).", false)
                            }
                        }
                        KapselKnopf(symbol: "folder", titel: "Im Finder zeigen") { mitPaket { p, _ in CadExport.ordnerZeigen(p) } }
                    }
                    KapselKnopf(symbol: "xmark", titel: "Schließen") { schliessen() }
                }
                .disabled(arbeitet)
            }
            .padding(24)
        }
        .frame(width: 560)
        .frame(maxHeight: 640)
        .background(Farbe.grund2)
    }

    private func mitPaket(_ aktion: @escaping @MainActor (CadPaket, [URL]) async throws -> Void) {
        guard !arbeitet else { return }
        arbeitet = true
        Task {
            defer { arbeitet = false }
            do {
                // Neuester Stand von der Platte (auch Änderungen aus dem Gespräch oder von Astra, seit das Blatt offen ist).
                let id = basis.id
                var b: Cad.Entwurf
                let v: Cad.CadVersion
                if let version {
                    await CadSpeicher.einreihen {}
                    b = await Task.detached { CadSpeicher.laden(id) }.value ?? basis
                    v = version
                } else {
                    // Laden, Version sichern und Speichern in einem Schritt der Schreibreihe: nichts dazwischen geht verloren.
                    final class Halter: @unchecked Sendable { var b: Cad.Entwurf?; var v: Cad.CadVersion? }
                    let h = Halter()
                    let titel = art.titel, zeit = Cad.jetztMs(), ersatz = basis
                    await CadSpeicher.einreihen {
                        let s = (CadSpeicher.laden(id) ?? ersatz).versionSichern(titel)
                        var mitZeit = s.entwurf
                        mitZeit.geaendert = zeit
                        CadSpeicher.speichern(mitZeit)
                        h.b = mitZeit; h.v = s.version
                    }
                    guard let hb = h.b, let hv = h.v else { return }
                    b = hb; v = hv
                    aktualisiert(hb)
                }
                let bb = b
                let p: CadPaket
                if let paket, paket.version.nr == v.nr { p = paket } else { p = try await Task.detached { try CadExport.paket(bb, v) }.value }
                paket = p
                let fotos = gewaehlteFotos.map { CadSpeicher.foto(id, $0) }.filter { FileManager.default.fileExists(atPath: $0.path) }
                try await aktion(p, fotos)
            } catch {
                meldung = ("Fehlgeschlagen: " + error.localizedDescription, true)
                log("fehler", "Drucker-Skill: Übergabe", wo: "Drucker-Skill", fehler: error.localizedDescription, ursache: error)
            }
        }
    }
}
