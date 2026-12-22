import Foundation

/// Persistente Liste der gepflegten Modelle. 1:1-Port von Services/ModelRegistry.cs.
///
/// Die Liste liegt im Repo (~/proggs/OpenLauncher/models.json) - NICHT im Anwendungsdatenordner.
/// Sie enthaelt keine Geheimnisse (nur Modell-IDs, Anzeigenamen, Sortierung) und ist damit auf
/// Windows und macOS dieselbe Datei: was auf einem Rechner gepflegt wird, ist nach Commit und Push
/// ueberall identisch vorhanden.
final class ModelRegistry {
    private static let gpt56SolSlug = "gpt-5.6-sol"
    private static let gpt56SolFastSlug = "gpt-5.6-sol-fast"
    private static let gpt56TerraSlug = "gpt-5.6-terra"
    private static let gpt56TerraFastSlug = "gpt-5.6-terra-fast"
    private static let gpt56LunaSlug = "gpt-5.6-luna"
    private static let gpt56LunaFastSlug = "gpt-5.6-luna-fast"

    private static let claudeOpus5Slug = "claude-opus-5[1m]"

    /// Anthropic-Modelle, die auch in bereits gespeicherte models.json nachgetragen werden
    /// (einmalig, per knownSyncedModelSlugs gemerkt - manuell entfernte Modelle bleiben weg).
    private static let anthropicModels: [(slug: String, displayName: String)] = [
        (claudeOpus5Slug, "Claude Opus 5 (1M)"),
        ("claude-haiku-5-5", "Claude Haiku 5.5")
    ]

    /// Hebt die grossen Anthropic-Modelle auf ihre 1M-Kontext-Variante. Der Launcher reicht den
    /// Slug unveraendert an "claude --model" weiter; ohne "[1m]" startet Claude Code mit dem
    /// Standard-Kontextfenster. Laeuft genau einmal (Merker = neuer Slug in knownSyncedModelSlugs),
    /// damit eine spaetere manuelle Rueckstellung bestehen bleibt.
    private static let anthropicOneMillionMigrations: [(oldSlug: String, newSlug: String, displayName: String)] = [
        ("claude-opus-5", claudeOpus5Slug, "Claude Opus 5 (1M)"),
        ("claude-fable-5", "claude-fable-5-1[1m]", "Claude Fable 5.1 (1M)"),
        ("claude-sonnet-5", "claude-sonnet-5[1m]", "Claude Sonnet 5 (1M)"),
        ("claude-opus-4-8", "claude-opus-4-8[1m]", "Claude Opus 4.8 (1M)"),
        // Sonnet 5.5 loest Sonnet 5 ab: der bisherige Eintrag wird einmalig umgestellt.
        ("claude-sonnet-5[1m]", "claude-sonnet-5-5[1m]", "Claude Sonnet 5.5 (1M)"),
        // Fable 5.2 loest Fable 5.1 ab: der bisherige Eintrag wird einmalig umgestellt (Windows 1.24.120).
        ("claude-fable-5-1[1m]", "claude-fable-5-2[1m]", "Claude Fable 5.2 (1M)"),
        // Opus 5.6 und Sonnet 5.6 loesen 5.5 ab (Windows 1.24.144, 21.12.2026): der bisherige Eintrag wird einmalig umgestellt.
        ("claude-opus-5-5[1m]", "claude-opus-5-6[1m]", "Claude Opus 5.6 (1M)"),
        ("claude-sonnet-5-5[1m]", "claude-sonnet-5-6[1m]", "Claude Sonnet 5.6 (1M)")
    ]

    private static var anthropicManagedSlugs: [String] {
        anthropicModels.map(\.slug) + anthropicOneMillionMigrations.map(\.newSlug)
    }

    private static let gpt56Models: [(slug: String, displayName: String)] = [
        ("gpt-6.3-astra", "GPT-6.3 Astra"),
        ("gpt-6.2-sol", "GPT-6.2 Sol"),
        ("gpt-6.1-terra", "GPT-6.1 Terra"),
        (gpt56TerraSlug, "GPT-5.6 Terra"),
        ("gpt-6-luna", "GPT-6 Luna")
    ]

    /// GPT-6-Modelle, die einmalig nachgetragen werden. Sie stehen (noch) nicht nativ im
    /// OpenCode-Katalog und laufen deshalb wie GPT-6.3 Astra als Direktmodell (isUserDefined),
    /// damit configureProvider den provider.openai.models-Eintrag schreibt.
    private static let gpt6Models: [(slug: String, displayName: String)] = [
        ("gpt-6.2-sol", "GPT-6.2 Sol"),
        ("gpt-6.1-terra", "GPT-6.1 Terra"),
        ("gpt-6-luna", "GPT-6 Luna")
    ]

    /// GPT-6.2 Sol loest GPT-6 Sol ab: der bisherige Eintrag wird einmalig umgestellt
    /// (Merker: neuer Slug in knownSyncedModelSlugs), damit er nicht doppelt erscheint.
    private static let gpt6Migrations: [(oldSlug: String, newSlug: String, displayName: String)] = [
        ("gpt-6-sol", "gpt-6.2-sol", "GPT-6.2 Sol"),
        ("gpt-6.1-sol", "gpt-6.2-sol", "GPT-6.2 Sol"),
        // GPT-6.3 Astra ersetzt 6.2 Astra (Frank, 11.12.2026); ein Eintrag behaelt so Platz und eigenen Namen.
        ("gpt-6-astra", "gpt-6.3-astra", "GPT-6.3 Astra"),
        ("gpt-6.2-astra", "gpt-6.3-astra", "GPT-6.3 Astra")
    ]

    static let moonshotGroupId = "moonshot"
    static let moonshotProviderId = "kimi-code-plan-global"
    /// Kimi-Vorgaben bis 1.24.45, als die Moonshot-Gruppe noch keinen Nachtrags-Merker fuehrte.
    private static let legacyMoonshotSlugs = ["k3", "k3-256k", "kimi-for-coding", "kimi-for-coding-highspeed"]
    static let googleGroupId = "google"
    static let googleProviderId = "google"

    /// Modelle der ersten Google-Reihe (Gemini CLI), die agy mit Privat-Abo nicht anbietet.
    private static let retiredGeminiCliSlugs = [
        "auto", "gemini-3.1-pro-preview", "gemini-3-pro-preview", "gemini-3.5-flash",
        "gemini-3-flash-preview", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite"
    ]

    private static var filePath: String {
        (Paths.repoRoot as NSString).appendingPathComponent("models.json")
    }

    private static var legacyFilePath: String {
        (Paths.appSupport as NSString).appendingPathComponent("models.json")
    }

    private static let nvidiaProviderId = ModelEntry.nvidiaProviderId
    private static let nvidiaProviderName = "NVIDIA"

    var groups: [ModelGroupEntry] = []

    static func load() -> ModelRegistry {
        let registry = ModelRegistry()
        migrateLegacyFile()

        if Paths.fileExists(filePath), let data = FileManager.default.contents(atPath: filePath) {
            if let parsed = try? JSONDecoder().decode([ModelGroupEntry].self, from: data),
               !parsed.isEmpty, parsed.contains(where: { !$0.id.isEmpty }) {
                registry.groups = parsed
                registry.repairAndNormalize()
                registry.applyStoredLayout()
                registry.save()
                Logger.shared.info("ModelRegistry", "load", "\(parsed.count) Modellgruppen geladen", ["filePath": filePath])
                return registry
            }

            // Alte Fassung: flache Modell-Liste ohne Gruppen.
            if let oldList = try? JSONDecoder().decode([ModelEntry].self, from: data),
               oldList.contains(where: { !$0.slug.isEmpty }) {
                registry.groups = createDefaults(openRouterModels: oldList)
                registry.applyStoredLayout()
                registry.save()
                Logger.shared.info("ModelRegistry", "load", "\(oldList.count) Modelle aus alter Liste migriert", ["filePath": filePath])
                return registry
            }

            Logger.shared.warn("ModelRegistry", "load", "models.json nicht lesbar, Defaults werden verwendet")
            backupBrokenFile()
        }

        registry.groups = createDefaults()
        registry.applyStoredLayout()
        registry.save()
        return registry
    }

    /// Eine nicht lesbare models.json (z. B. Git-Konfliktmarker nach einem Update) wird gleich durch die
    /// Defaults ueberschrieben -- Modell-Liste, Reihenfolge und Hidden-State waeren verloren. Vorher eine
    /// Kopie ablegen, damit sich der Stand wiederherstellen laesst (Windows 1.24.119).
    private static func backupBrokenFile() {
        guard FileManager.default.fileExists(atPath: filePath) else { return }
        let stempel = DateFormatter()
        stempel.locale = Locale(identifier: "en_US_POSIX")
        stempel.dateFormat = "yyyyMMdd-HHmmss"
        let backup = filePath + ".defekt-" + stempel.string(from: Date())
        do {
            try? FileManager.default.removeItem(atPath: backup)
            try FileManager.default.copyItem(atPath: filePath, toPath: backup)
            Logger.shared.warn("ModelRegistry", "backupBrokenFile", "Defekte Modell-Liste gesichert", ["backup": backup])
        } catch {
            Logger.shared.warn("ModelRegistry", "backupBrokenFile", "Sicherung fehlgeschlagen: \(error.localizedDescription)")
        }
    }

    /// Uebernimmt eine Modell-Liste vom frueheren Ort einmalig ins Repo. Kopiert statt verschoben:
    /// die alte Datei bleibt als Sicherheitsnetz liegen. Existiert im Repo bereits eine Liste
    /// (etwa frisch aus Git geholt), gilt diese.
    private static func migrateLegacyFile() {
        guard !Paths.fileExists(filePath), Paths.fileExists(legacyFilePath) else { return }
        Paths.ensureDirectory(Paths.repoRoot)
        do {
            try FileManager.default.copyItem(atPath: legacyFilePath, toPath: filePath)
            Logger.shared.info("ModelRegistry", "migrateLegacyFile", "Modell-Liste ins Repo uebernommen",
                               ["legacy": legacyFilePath, "target": filePath])
        } catch {
            Logger.shared.warn("ModelRegistry", "migrateLegacyFile", "Uebernahme fehlgeschlagen: \(error.localizedDescription)")
        }
    }

    func save() {
        Paths.ensureDirectory(Paths.repoRoot)
        // Ueber JSONNode statt JSONEncoder: nur so entsteht byte-gleiche Ausgabe zum Windows-
        // Launcher (Schluesselreihenfolge, "Key": Value, zwei Leerzeichen Einrueckung). models.json
        // liegt im Repo und wird von beiden Seiten geschrieben - unterschiedliche Formatierung
        // wuerde bei jedem Start einen Riesen-Diff und Abgleich-Konflikte erzeugen.
        let json = JSONNode.array(groups.map(\.jsonNode)).serialized()
        // Unveraenderten Inhalt nicht neu schreiben: keine Scheinaenderung bei jedem Start.
        if let vorhanden = try? String(contentsOfFile: ModelRegistry.filePath, encoding: .utf8), vorhanden == json { return }
        if !Paths.writeAtomic(json, to: ModelRegistry.filePath) {
            Logger.shared.error("ModelRegistry", "save", "Modell-Liste konnte nicht geschrieben werden")
        }
    }

    // ===================== Bearbeiten =====================

    // ===================== Anordnung (Reihenfolge + Sichtbarkeit) =====================

    /// Gegenstueck zu ModelRegistry.cs (Windows 1.24.133): Die gemeinsame Modell-Anordnung aller Rechner
    /// (Gruppenreihenfolge, je Gruppe die Modelle mit Name, eigenem Eintrag, Ausgeblendet, dazu entfernte
    /// Modelle) liegt versioniert in model-layout.json, wird NUR bei Bedienaktionen geschrieben und sofort
    /// committet und gepusht und beim Laden sowie nach jedem Repo-Abgleich ueber models.json gelegt.
    static var layoutPath: String {
        (Paths.repoRoot as NSString).appendingPathComponent("model-layout.json")
    }

    private struct LayoutModel: Decodable {
        var Slug: String = ""
        var Name: String = ""
        var EigenerName: Bool = false
        var Eigen: Bool = false
        var Ausgeblendet: Bool = false
    }

    private struct ModelLayout: Decodable {
        var Gruppen: [String] = []
        var Modelle: [String: [LayoutModel]] = [:]
        var Entfernt: [String: [String]] = [:]
    }

    static let layoutRepoPath = "OpenLauncher/model-layout.json"
    private var layoutText: String?
    private var removedSinceSave: [String: Set<String>] = [:]
    /// Ein lokaler, noch nicht gepushter Stand: solange gilt er und wird nie vom GitHub-Stand ueberschrieben.
    private(set) var layoutPending = false
    private var layoutVersion = 0
    /// Eine serielle Warteschlange fuer Lesen von und Schreiben nach GitHub: nie zwei git-Laeufe gleichzeitig.
    static let layoutGitQueue = DispatchQueue(label: "OpenLauncher.LayoutGit")
    private var layoutPushQueued = false

    private static func readLayout() -> (layout: ModelLayout, text: String)? {
        guard let raw = try? String(contentsOfFile: layoutPath, encoding: .utf8) else { return nil }
        let text = raw.replacingOccurrences(of: "\r\n", with: "\n")
        guard let data = text.data(using: .utf8),
              let layout = try? JSONDecoder().decode(ModelLayout.self, from: data) else {
            Logger.shared.warn("ModelRegistry", "readLayout", "Anordnung nicht lesbar", ["path": layoutPath])
            return nil
        }
        return (layout, text)
    }

    private static func layoutList<T>(_ map: [String: [T]], _ groupId: String) -> [T]? {
        map.first { $0.key.caseInsensitiveCompare(groupId) == .orderedSame }?.value
    }

    func applyStoredLayout() {
        guard let stored = ModelRegistry.readLayout() else { return }
        layoutText = stored.text
        _ = applyLayout(stored.layout)
    }

    /// Nach einem Repo-Abgleich: hat ein anderer Rechner eine neue Anordnung gepusht, sie uebernehmen.
    func reloadLayoutIfChanged() -> Bool {
        guard !layoutPending, let stored = ModelRegistry.readLayout(),
              stored.text.trimmingCharacters(in: .newlines) != layoutText?.trimmingCharacters(in: .newlines) else { return false }
        layoutText = stored.text
        let changed = applyLayout(stored.layout)
        if changed { save() }
        Logger.shared.info("ModelRegistry", "reloadLayoutIfChanged", "Neue Anordnung aus dem Repo übernommen", ["changed": "\(changed)"])
        return changed
    }

    /// Uebernimmt die von GitHub gelesene Anordnung (RepoSync.readUpstreamFile), wenn ein anderer Rechner
    /// etwas geaendert hat. Laeuft beim Start, bei jeder Aktivierung und jede Minute.
    func applyUpstreamLayout(_ raw: String) -> Bool {
        let text = raw.replacingOccurrences(of: "\r\n", with: "\n").trimmingCharacters(in: .newlines)
        guard !layoutPending, text != layoutText?.trimmingCharacters(in: .newlines),
              let data = text.data(using: .utf8),
              let layout = try? JSONDecoder().decode(ModelLayout.self, from: data) else { return false }
        layoutText = text
        let changed = applyLayout(layout)
        if changed { save() }
        // Datei auf den GitHub-Stand bringen und vormerken: dann blockiert sie kein spaeteres Vorspulen.
        let onDisk = (try? String(contentsOfFile: ModelRegistry.layoutPath, encoding: .utf8))?.trimmingCharacters(in: .newlines)
        if onDisk != text, Paths.writeAtomic(text, to: ModelRegistry.layoutPath) {
            ModelRegistry.layoutGitQueue.async { RepoSync.stageFile(ModelRegistry.layoutRepoPath) }
        }
        Logger.shared.info("ModelRegistry", "applyUpstreamLayout", "Anordnung von GitHub übernommen", ["changed": "\(changed)"])
        return changed
    }

    private func applyLayout(_ layout: ModelLayout) -> Bool {
        var changed = false
        var target = 0
        for id in layout.Gruppen {
            guard let index = groups.firstIndex(where: { $0.id.caseInsensitiveCompare(id) == .orderedSame }),
                  index >= target else { continue }
            if index != target { groups.insert(groups.remove(at: index), at: target); changed = true }
            target += 1
        }
        for group in groups {
            let entries = ModelRegistry.layoutList(layout.Modelle, group.id) ?? []
            let removed = Set((ModelRegistry.layoutList(layout.Entfernt, group.id) ?? []).map { $0.lowercased() })
            let listed = Set(entries.map { $0.Slug.lowercased() })
            let before = group.models.count
            group.models.removeAll { removed.contains($0.slug.lowercased()) && !listed.contains($0.slug.lowercased()) }
            if group.models.count != before { changed = true }

            var position = 0
            for entry in entries where !entry.Slug.isEmpty {
                var index = group.models.firstIndex { $0.slug.caseInsensitiveCompare(entry.Slug) == .orderedSame }
                if index == nil {
                    // Auf einem anderen Rechner hinzugefuegt: eigene Eintraege uebernehmen. Katalogmodelle,
                    // die es hier nicht gibt (z. B. fremde LM-Studio-Modelle), nicht vortaeuschen.
                    guard entry.Eigen else { continue }
                    let added = ModelRegistry.model(entry.Slug, entry.Name.isEmpty ? ModelRegistry.toDisplayName(entry.Slug) : entry.Name,
                                                    group.providerId, group.providerName)
                    added.isUserDefined = true
                    added.hasCustomDisplayName = entry.EigenerName
                    group.models.insert(added, at: min(position, group.models.count))
                    index = min(position, group.models.count - 1)
                    changed = true
                }
                guard let found = index, found >= position else { continue }
                if found != position { group.models.insert(group.models.remove(at: found), at: position); changed = true }
                let model = group.models[position]
                if model.isHidden != entry.Ausgeblendet { model.isHidden = entry.Ausgeblendet; changed = true }
                if entry.Eigen && !model.isUserDefined { model.isUserDefined = true; changed = true }
                if entry.EigenerName, !entry.Name.isEmpty, !model.hasCustomDisplayName || model.displayName != entry.Name {
                    model.displayName = entry.Name
                    model.hasCustomDisplayName = true
                    changed = true
                }
                else if !entry.EigenerName && model.hasCustomDisplayName {
                    // Eigener Name wurde auf einem anderen Rechner zurueckgesetzt.
                    model.hasCustomDisplayName = false
                    model.displayName = entry.Name.isEmpty ? ModelRegistry.toDisplayName(model.slug) : entry.Name
                    changed = true
                }
                position += 1
            }
        }
        return changed
    }

    /// Speichert nach einer Bedienaktion Katalog und Anordnung und pusht die Anordnung.
    func saveUserChange() {
        save()
        saveLayout()
    }

    /// Merkt ein vom Nutzer entferntes Modell, damit es auf allen Rechnern verschwindet.
    private func markRemoved(_ group: ModelGroupEntry, _ slug: String) {
        removedSinceSave[group.id.lowercased(), default: []].insert(slug)
    }

    private func saveLayout() {
        // Grundlage ist der zuletzt uebernommene Stand (auch von GitHub), nicht unbedingt die Datei.
        let old = layoutText.flatMap { $0.data(using: .utf8) }.flatMap { try? JSONDecoder().decode(ModelLayout.self, from: $0) }
            ?? ModelRegistry.readLayout()?.layout
        let modelle = JSONNode.object()
        let entfernt = JSONNode.object()
        var ids: [String] = []
        func contains(_ list: [String], _ slug: String) -> Bool {
            list.contains { $0.caseInsensitiveCompare(slug) == .orderedSame }
        }
        func node(_ slug: String, _ name: String, _ eigenerName: Bool, _ eigen: Bool, _ ausgeblendet: Bool) -> JSONNode {
            let n = JSONNode.object()
            n["Slug"] = .string(slug)
            n["Name"] = .string(name)
            n["EigenerName"] = .bool(eigenerName)
            n["Eigen"] = .bool(eigen)
            n["Ausgeblendet"] = .bool(ausgeblendet)
            return n
        }
        for group in groups {
            ids.append(group.id)
            let local = group.models.map(\.slug)
            var removed: [String] = []
            for slug in (ModelRegistry.layoutList(old?.Entfernt ?? [:], group.id) ?? []) + Array(removedSinceSave[group.id.lowercased()] ?? [])
            where !contains(local, slug) && !contains(removed, slug) {
                removed.append(slug)
            }
            var nodes = group.models.map { node($0.slug, $0.displayName, $0.hasCustomDisplayName, $0.isUserDefined, $0.isHidden) }
            // Eintraege, die es nur auf anderen Rechnern gibt (z. B. deren LM-Studio-Modelle), behalten.
            for entry in ModelRegistry.layoutList(old?.Modelle ?? [:], group.id) ?? []
            where !contains(local, entry.Slug) && !contains(removed, entry.Slug) {
                nodes.append(node(entry.Slug, entry.Name, entry.EigenerName, entry.Eigen, entry.Ausgeblendet))
            }
            modelle[group.id] = .array(nodes)
            entfernt[group.id] = .array(removed.map { JSONNode.string($0) })
        }
        for id in old?.Gruppen ?? [] where !contains(ids, id) {
            ids.append(id)
            if let list = ModelRegistry.layoutList(old?.Modelle ?? [:], id) {
                modelle[id] = .array(list.map { node($0.Slug, $0.Name, $0.EigenerName, $0.Eigen, $0.Ausgeblendet) })
            }
            if let list = ModelRegistry.layoutList(old?.Entfernt ?? [:], id) { entfernt[id] = .array(list.map { JSONNode.string($0) }) }
        }
        removedSinceSave = [:]
        let root = JSONNode.object()
        root["Gruppen"] = .array(ids.map { JSONNode.string($0) })
        root["Modelle"] = modelle
        root["Entfernt"] = entfernt
        let json = root.serialized()
        if json == layoutText { return }
        guard Paths.writeAtomic(json, to: ModelRegistry.layoutPath) else {
            Logger.shared.error("ModelRegistry", "saveLayout", "Anordnung konnte nicht geschrieben werden")
            return
        }
        layoutText = json
        layoutPending = true
        layoutVersion += 1
        pushLayout(delay: 3)
    }

    /// Legt die zuletzt uebernommene Anordnung erneut ueber die Gruppen, etwa nachdem ein Katalog-Abgleich
    /// (LM Studio, OpenRouter) Modelle hinzugefuegt hat: bekannte Modelle behalten Platz und Sichtbarkeit.
    private func reapplyCurrentLayout() {
        guard let data = layoutText?.data(using: .utf8),
              let layout = try? JSONDecoder().decode(ModelLayout.self, from: data) else { return }
        _ = applyLayout(layout)
    }

    /// Pusht die Anordnung im Hintergrund, entprellt (mehrere schnelle Aenderungen = ein Commit), auf der
    /// gemeinsamen git-Warteschlange und nie auf dem Main-Thread. Scheitert er, bleibt der Stand ausstehend und
    /// der naechste Minutenabgleich versucht es erneut.
    func pushLayout(delay: TimeInterval) {
        guard !layoutPushQueued else { return }
        layoutPushQueued = true
        let version = layoutVersion
        ModelRegistry.layoutGitQueue.asyncAfter(deadline: .now() + delay) { [weak self] in
            let result = RepoSync.pushFileOnUpstream(ModelRegistry.layoutRepoPath, message: "OpenLauncher: Modell-Anordnung der Seitenleiste geändert")
            DispatchQueue.main.async {
                guard let self else { return }
                self.layoutPushQueued = false
                if result.ok {
                    if version == self.layoutVersion { self.layoutPending = false } else { self.pushLayout(delay: 0) }
                    Logger.shared.info("ModelRegistry", "pushLayout", result.message)
                } else {
                    Logger.shared.warn("ModelRegistry", "pushLayout", result.message)
                }
            }
        }
    }

    @discardableResult
    func addModel(_ group: ModelGroupEntry, slug rawSlug: String, displayName: String) -> Bool {
        let slug = ModelRegistry.normalizeSlugForGroup(rawSlug, providerId: group.providerId)
        if group.models.contains(where: { $0.slug.caseInsensitiveCompare(slug) == .orderedSame }) {
            Logger.shared.warn("ModelRegistry", "addModel", "Slug existiert bereits: \(slug)")
            return false
        }
        let trimmed = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        group.models.append(ModelEntry(
            slug: slug,
            displayName: trimmed.isEmpty ? ModelRegistry.toDisplayName(slug) : trimmed,
            providerId: group.providerId,
            providerName: group.providerName,
            hasCustomDisplayName: !trimmed.isEmpty,
            isUserDefined: true
        ))
        saveUserChange()
        Logger.shared.info("ModelRegistry", "addModel", "hinzugefügt: \(slug)", ["group": group.title])
        return true
    }

    /// Bearbeitet einen bestehenden Eintrag: Modell-ID (Slug inkl. Parameter wie "[1m]"),
    /// Anzeigename und optional die Kategorie. false, wenn der Ziel-Slug dort schon existiert.
    @discardableResult
    func updateModel(_ group: ModelGroupEntry, model: ModelEntry, targetGroup: ModelGroupEntry,
                     slug: String, displayName: String) -> Bool {
        guard let index = group.models.firstIndex(where: { $0 === model }) else { return false }

        let normalized = ModelRegistry.normalizeSlugForGroup(slug, providerId: targetGroup.providerId)
        if normalized.trimmingCharacters(in: .whitespaces).isEmpty { return false }
        if targetGroup.models.contains(where: { $0 !== model && $0.slug.caseInsensitiveCompare(normalized) == .orderedSame }) {
            Logger.shared.warn("ModelRegistry", "updateModel", "Slug existiert bereits: \(normalized)", ["group": targetGroup.title])
            return false
        }

        let oldSlug = model.slug
        let trimmedName = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let hasCustomName = !trimmedName.isEmpty

        // Der alte Slug darf im OpenRouterFree-Sync nicht wieder auftauchen (gleiche Logik wie beim
        // Entfernen) - sonst legte der naechste Abgleich das umbenannte Modell erneut daneben an.
        if oldSlug.caseInsensitiveCompare(normalized) != .orderedSame, ModelRegistry.isLiveCatalogGroup(group.id) {
            ModelRegistry.addUnique(&group.hiddenModelSlugs, oldSlug)
            ModelRegistry.addUnique(&group.knownSyncedModelSlugs, oldSlug)
        }

        if group !== targetGroup {
            group.models.remove(at: index)
            if ModelRegistry.isLiveCatalogGroup(group.id) {
                ModelRegistry.addUnique(&group.hiddenModelSlugs, oldSlug)
                ModelRegistry.addUnique(&group.knownSyncedModelSlugs, oldSlug)
            }
            model.providerId = targetGroup.providerId
            model.providerName = targetGroup.providerName
            targetGroup.models.append(model)
        }

        model.slug = normalized
        model.displayName = hasCustomName ? trimmedName : ModelRegistry.toDisplayName(normalized)
        model.hasCustomDisplayName = hasCustomName
        model.isUserDefined = true

        if group !== targetGroup || oldSlug.caseInsensitiveCompare(normalized) != .orderedSame {
            markRemoved(group, oldSlug)
        }
        saveUserChange()
        Logger.shared.info("ModelRegistry", "updateModel", "bearbeitet: \(oldSlug) -> \(normalized)",
                           ["group": group.title, "target": targetGroup.title])
        return true
    }

    func removeAt(_ group: ModelGroupEntry, index: Int) {
        guard index >= 0 && index < group.models.count else { return }
        let model = group.models.remove(at: index)
        markRemoved(group, model.slug)
        if ModelRegistry.isLiveCatalogGroup(group.id) {
            ModelRegistry.addUnique(&group.hiddenModelSlugs, model.slug)
            ModelRegistry.addUnique(&group.knownSyncedModelSlugs, model.slug)
        }
        saveUserChange()
        Logger.shared.info("ModelRegistry", "removeAt", "entfernt: \(model.slug)", ["group": group.title])
    }

    func moveModel(_ group: ModelGroupEntry, from: Int, to rawTo: Int) {
        guard from >= 0 && from < group.models.count else { return }
        var to = rawTo
        if to < 0 { to = 0 }
        if to > group.models.count { to = group.models.count }
        if from == to { return }
        let item = group.models.remove(at: from)
        if to > from { to -= 1 }
        group.models.insert(item, at: Swift.min(Swift.max(to, 0), group.models.count))
        saveUserChange()
        Logger.shared.info("ModelRegistry", "moveModel", "\(group.title):\(from) -> \(to)")
    }

    @discardableResult
    func moveModel(_ sourceGroup: ModelGroupEntry, from: Int, to targetGroup: ModelGroupEntry, index rawTo: Int) -> Bool {
        if sourceGroup === targetGroup {
            moveModel(sourceGroup, from: from, to: rawTo)
            return true
        }
        guard from >= 0 && from < sourceGroup.models.count else { return false }

        let item = sourceGroup.models[from]
        let targetSlug = ModelRegistry.normalizeSlugForGroup(item.slug, providerId: targetGroup.providerId)
        if targetGroup.models.contains(where: { $0.slug.caseInsensitiveCompare(targetSlug) == .orderedSame }) {
            Logger.shared.warn("ModelRegistry", "moveModel", "Ziel enthält Slug bereits: \(targetSlug)",
                               ["source": sourceGroup.title, "target": targetGroup.title])
            return false
        }

        sourceGroup.models.remove(at: from)
        markRemoved(sourceGroup, item.slug)
        item.slug = targetSlug
        item.providerId = targetGroup.providerId
        item.providerName = targetGroup.providerName
        var to = rawTo
        if to < 0 { to = targetGroup.models.count }
        if to > targetGroup.models.count { to = targetGroup.models.count }
        targetGroup.models.insert(item, at: to)
        saveUserChange()
        Logger.shared.info("ModelRegistry", "moveModel", "\(sourceGroup.title):\(from) -> \(targetGroup.title):\(to)")
        return true
    }

    func moveGroup(from: Int, to: Int) {
        guard from >= 0, from < groups.count, to >= 0, to < groups.count, from != to else { return }
        let item = groups.remove(at: from)
        groups.insert(item, at: to)
        saveUserChange()
        Logger.shared.info("ModelRegistry", "moveGroup", "\(from) -> \(to)")
    }

    // ===================== Sync =====================

    func syncOpenRouterFreeModels(_ remoteModels: [ModelEntry]) {
        syncGroupModels(groupId: "openrouter-free", remoteModels: remoteModels)
    }

    func syncOpenRouterModels(_ remoteModels: [ModelEntry]) {
        syncGroupModels(groupId: "openrouter", remoteModels: remoteModels)
    }

    func syncOpenCodeZenFreeModels(_ remoteModels: [ModelEntry]) {
        syncGroupModels(groupId: "opencode-zen-free", remoteModels: remoteModels)
    }

    /// Gleicht die Gruppe "LM Studio" mit den Modellen ab, die der lokale LM-Studio-Server gerade
    /// anbietet. Entfernte Modelle wandern in die Ausgeblendet-Liste, eigene Eintraege und
    /// Umbenennungen bleiben erhalten - gleiche Regeln wie beim OpenRouterFree-Sync.
    func syncLmStudioModels(_ localModels: [ModelEntry]) {
        syncGroupModels(groupId: "lmstudio", remoteModels: localModels)
    }

    private func syncGroupModels(groupId: String, remoteModels: [ModelEntry]) {
        guard let group = groups.first(where: { $0.id.caseInsensitiveCompare(groupId) == .orderedSame }) else { return }

        var seen = Set<String>()
        let remote: [ModelEntry] = remoteModels
            .filter { !$0.slug.trimmingCharacters(in: .whitespaces).isEmpty }
            .filter { seen.insert($0.slug.lowercased()).inserted }
            .map { ModelRegistry.normalizeModel($0, providerId: group.providerId, providerName: group.providerName) }
        if remote.isEmpty { return }

        let currentSlugs = Set(group.models.map { $0.slug.lowercased() })
        if group.knownSyncedModelSlugs.isEmpty {
            for model in group.models { ModelRegistry.addUnique(&group.knownSyncedModelSlugs, model.slug) }
        }

        for known in group.knownSyncedModelSlugs where !currentSlugs.contains(known.lowercased()) {
            ModelRegistry.addUnique(&group.hiddenModelSlugs, known)
        }

        let hiddenSlugs = Set(group.hiddenModelSlugs.map { $0.lowercased() })
        var remoteBySlug: [String: ModelEntry] = [:]
        for model in remote { remoteBySlug[model.slug.lowercased()] = model }
        var merged: [ModelEntry] = []

        for existing in group.models {
            let key = existing.slug.lowercased()
            if hiddenSlugs.contains(key) { continue }
            guard let remoteModel = remoteBySlug[key] else {
                // Selbst hinzugefuegte/bearbeitete Eintraege ueberleben den Sync auch dann, wenn ihr
                // Slug in der Remote-Liste fehlt. Ausgeblendete Eintraege muessen ebenfalls erhalten
                // bleiben, damit sie in der Wiederherstellungsansicht nicht verloren gehen.
                if existing.isUserDefined || existing.isHidden { merged.append(existing) }
                continue
            }
            existing.providerId = group.providerId
            existing.providerName = group.providerName
            if !existing.hasCustomDisplayName { existing.displayName = remoteModel.displayName }
            // Ladezustand kommt IMMER frisch vom Abgleich - auch bei selbst benannten Eintraegen.
            existing.lmStudioLoadedContext = remoteModel.lmStudioLoadedContext
            merged.append(existing)
        }

        var mergedSlugs = Set(merged.map { $0.slug.lowercased() })
        for remoteModel in remote {
            let key = remoteModel.slug.lowercased()
            if hiddenSlugs.contains(key) || mergedSlugs.contains(key) { continue }
            merged.append(remoteModel)
            mergedSlugs.insert(key)
        }

        group.models = merged
        var uniqueRemote: [String] = []
        for model in remote { ModelRegistry.addUnique(&uniqueRemote, model.slug) }
        group.knownSyncedModelSlugs = uniqueRemote
        var uniqueHidden: [String] = []
        for slug in group.hiddenModelSlugs { ModelRegistry.addUnique(&uniqueHidden, slug) }
        group.hiddenModelSlugs = uniqueHidden
        reapplyCurrentLayout()

        save()
        Logger.shared.info("ModelRegistry", "syncGroupModels",
                           "\(group.title): \(group.models.count) sichtbare, \(group.hiddenModelSlugs.count) ausgeblendete Modelle")
    }

    // ===================== Reparatur / Normalisierung =====================

    private func repairAndNormalize() {
        for defaults in ModelRegistry.createDefaults() {
            guard let group = groups.first(where: { $0.id.caseInsensitiveCompare(defaults.id) == .orderedSame }) else {
                // Moonshot AI (Kimi) gehoert direkt unter OpenAI, Google (Gemini) direkt unter Moonshot AI
                // -- nicht ans Ende hinter LM Studio.
                let anchorId: String? = switch defaults.id.lowercased() {
                case ModelRegistry.moonshotGroupId: "openai"
                case ModelRegistry.googleGroupId: ModelRegistry.moonshotGroupId
                default: nil
                }
                if let anchorId,
                   let anchorIndex = groups.firstIndex(where: { $0.id.caseInsensitiveCompare(anchorId) == .orderedSame }) {
                    groups.insert(defaults, at: anchorIndex + 1)
                } else {
                    groups.append(defaults)
                }
                continue
            }
            group.providerId = defaults.providerId
            group.providerName = defaults.providerName
            group.title = defaults.title

            if (group.models.isEmpty || group.models.allSatisfy { $0.slug.trimmingCharacters(in: .whitespaces).isEmpty }),
               group.id.caseInsensitiveCompare("openai") != .orderedSame {
                group.models = defaults.models
                continue
            }

            var seen = Set<String>()
            group.models = group.models
                .filter { !$0.slug.trimmingCharacters(in: .whitespaces).isEmpty }
                .filter { seen.insert($0.slug.lowercased()).inserted }

            for model in group.models {
                model.providerId = group.providerId
                model.providerName = group.providerName
                if model.displayName.trimmingCharacters(in: .whitespaces).isEmpty {
                    model.displayName = ModelRegistry.toDisplayName(model.slug)
                }
            }

            var uniqueHidden: [String] = []
            for slug in group.hiddenModelSlugs where !slug.trimmingCharacters(in: .whitespaces).isEmpty {
                ModelRegistry.addUnique(&uniqueHidden, slug)
            }
            group.hiddenModelSlugs = uniqueHidden

            var uniqueKnown: [String] = []
            for slug in group.knownSyncedModelSlugs where !slug.trimmingCharacters(in: .whitespaces).isEmpty {
                ModelRegistry.addUnique(&uniqueKnown, slug)
            }
            group.knownSyncedModelSlugs = uniqueKnown

            if group.id.caseInsensitiveCompare("openai") == .orderedSame {
                for definition in ModelRegistry.gpt56Models {
                    if !group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                        if !group.models.contains(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                            group.models.append(ModelRegistry.model(definition.slug, definition.displayName, "openai", "OpenAI"))
                        }
                        ModelRegistry.addUnique(&group.knownSyncedModelSlugs, definition.slug)
                    }
                    if let model = group.models.first(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }),
                       !model.hasCustomDisplayName {
                        model.displayName = definition.displayName
                    }
                }

                for migration in ModelRegistry.gpt6Migrations {
                    if group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(migration.newSlug) == .orderedSame }) { continue }

                    let outdated = group.models.first { $0.slug.caseInsensitiveCompare(migration.oldSlug) == .orderedSame }
                    let alreadyPresent = group.models.contains { $0.slug.caseInsensitiveCompare(migration.newSlug) == .orderedSame }
                    if let outdated, !alreadyPresent {
                        outdated.slug = migration.newSlug
                        if !outdated.hasCustomDisplayName { outdated.displayName = migration.displayName }
                        Logger.shared.info("ModelRegistry", "repairAndNormalize",
                                           "GPT-6-Nachfolger gesetzt: \(migration.oldSlug) -> \(migration.newSlug)")
                    }
                    ModelRegistry.addUnique(&group.knownSyncedModelSlugs, migration.newSlug)
                }

                for definition in ModelRegistry.gpt6Models {
                    if group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(definition.slug) == .orderedSame }) { continue }
                    if !group.models.contains(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                        let entry = ModelRegistry.model(definition.slug, definition.displayName, "openai", "OpenAI")
                        entry.isUserDefined = true
                        group.models.append(entry)
                    }
                    ModelRegistry.addUnique(&group.knownSyncedModelSlugs, definition.slug)
                }

                // Altmodelle entfernen (auch ausgeblendete). Reihenfolge und Sichtbarkeit der uebrigen
                // bleiben unangetastet: frueher wurde hier bei jedem Start isHidden=false gesetzt, dadurch
                // kam z. B. GPT-5.6 Terra nach jedem Update wieder (Windows 1.24.133).
                let current = Set(ModelRegistry.gpt56Models.map { $0.slug })
                group.models.removeAll { !current.contains($0.slug.lowercased()) }
                for model in group.models {
                    model.isUserDefined = true
                }
            }

            if group.id.caseInsensitiveCompare(ModelRegistry.googleGroupId) == .orderedSame {
                // Die erste Google-Reihe (Windows 1.24.84) zielte auf die Gemini CLI; deren Modelle bedient
                // die Antigravity CLI mit Privat-Abo nicht -> einmalig entfernen, neue Vorgaben
                // einmalig nachtragen (danach bleiben Nutzer-Aenderungen unangetastet).
                group.models.removeAll { model in
                    ModelRegistry.retiredGeminiCliSlugs.contains { $0.caseInsensitiveCompare(model.slug) == .orderedSame }
                }
                for (index, definition) in defaults.models.enumerated() {
                    if group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(definition.slug) == .orderedSame }) { continue }
                    if !group.models.contains(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                        group.models.insert(definition, at: min(index, group.models.count))
                    }
                    ModelRegistry.addUnique(&group.knownSyncedModelSlugs, definition.slug)
                }
            }

            if group.id.caseInsensitiveCompare(ModelRegistry.moonshotGroupId) == .orderedSame {
                // Neue Kimi-Vorgaben (z. B. K3.1 Pro) einmalig nachtragen; danach bleiben
                // Nutzer-Aenderungen unangetastet. Gruppen von vor 1.24.46 haben keinen Merker:
                // ihre damaligen Vorgaben gelten als bekannt, damit geloeschte nicht zurueckkehren.
                if group.knownSyncedModelSlugs.isEmpty {
                    for slug in ModelRegistry.legacyMoonshotSlugs { ModelRegistry.addUnique(&group.knownSyncedModelSlugs, slug) }
                }
                for (index, definition) in defaults.models.enumerated() {
                    if group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(definition.slug) == .orderedSame }) { continue }
                    if !group.models.contains(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                        group.models.insert(definition, at: min(index, group.models.count))
                    }
                    ModelRegistry.addUnique(&group.knownSyncedModelSlugs, definition.slug)
                }
            }

            if group.id.caseInsensitiveCompare("entropic") == .orderedSame {
                // Zuerst die 1M-Umstellung, danach der Nachtrag: beide teilen sich den Merker
                // (neuer Slug in knownSyncedModelSlugs), sonst legte der Nachtrag Opus 5 nach der
                // Umstellung ein zweites Mal an.
                for migration in ModelRegistry.anthropicOneMillionMigrations {
                    if group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(migration.newSlug) == .orderedSame }) { continue }

                    let outdated = group.models.first { $0.slug.caseInsensitiveCompare(migration.oldSlug) == .orderedSame }
                    let alreadyPresent = group.models.contains { $0.slug.caseInsensitiveCompare(migration.newSlug) == .orderedSame }
                    if let outdated, !alreadyPresent {
                        outdated.slug = migration.newSlug
                        if !outdated.hasCustomDisplayName || outdated.displayName == "Claude Sonnet 5" {
                            outdated.displayName = migration.displayName
                        } else if outdated.displayName.lowercased().hasPrefix("claude fable 5.1") {
                            // Eigener Name wie "Claude Fable 5.1": nur die Versionsnummer mitziehen, den Rest behalten.
                            outdated.displayName = "Claude Fable 5.2" + outdated.displayName.dropFirst("Claude Fable 5.1".count)
                        } else if outdated.displayName.lowercased().hasPrefix("claude opus 5.5") {
                            outdated.displayName = "Claude Opus 5.6" + outdated.displayName.dropFirst("Claude Opus 5.5".count)
                        } else if outdated.displayName.lowercased().hasPrefix("claude sonnet 5.5") {
                            outdated.displayName = "Claude Sonnet 5.6" + outdated.displayName.dropFirst("Claude Sonnet 5.5".count)
                        }
                        Logger.shared.info("ModelRegistry", "repairAndNormalize",
                                           "1M-Variante gesetzt: \(migration.oldSlug) -> \(migration.newSlug)")
                    }
                    ModelRegistry.addUnique(&group.knownSyncedModelSlugs, migration.newSlug)
                }

                for definition in ModelRegistry.anthropicModels {
                    if !group.knownSyncedModelSlugs.contains(where: { $0.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                        if !group.models.contains(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }) {
                            group.models.insert(ModelRegistry.model(definition.slug, definition.displayName, "anthropic", "Anthropic"), at: 0)
                        }
                        ModelRegistry.addUnique(&group.knownSyncedModelSlugs, definition.slug)
                    }
                    if let model = group.models.first(where: { $0.slug.caseInsensitiveCompare(definition.slug) == .orderedSame }),
                       !model.hasCustomDisplayName {
                        model.displayName = definition.displayName
                    }
                }
            }
        }
    }

    // ===================== Vorgaben =====================

    private static func createDefaults(openRouterModels: [ModelEntry]? = nil) -> [ModelGroupEntry] {
        [
            createGroup("openrouter", "OpenRouter", "openrouter", "OpenRouter", normalizeOpenRouter(openRouterModels)),
            createGroup("entropic", "Anthropic", "anthropic", "Anthropic", [
                model(claudeOpus5Slug, "Claude Opus 5 (1M)", "anthropic", "Anthropic"),
                model("claude-fable-5-2[1m]", "Claude Fable 5.2 (1M)", "anthropic", "Anthropic"),
                model("claude-opus-4-8[1m]", "Claude Opus 4.8 (1M)", "anthropic", "Anthropic"),
                model("claude-sonnet-5-6[1m]", "Claude Sonnet 5.6 (1M)", "anthropic", "Anthropic"),
                model("claude-haiku-5-5", "Claude Haiku 5.5", "anthropic", "Anthropic"),
                model("claude-haiku-4-5", "Claude Haiku 4.5", "anthropic", "Anthropic"),
                model("claude-opus-4-7", "Claude Opus 4.7", "anthropic", "Anthropic"),
                model("claude-opus-4-6", "Claude Opus 4.6", "anthropic", "Anthropic"),
                model("claude-sonnet-4-6", "Claude Sonnet 4.6", "anthropic", "Anthropic"),
                model("claude-opus-4-5", "Claude Opus 4.5", "anthropic", "Anthropic"),
                model("claude-sonnet-4-5", "Claude Sonnet 4.5", "anthropic", "Anthropic")
            ]),
            createGroup("openrouter-free", "OpenRouterFree", "openrouter", "OpenRouter", [
                model("poolside/laguna-xs-2.1:free", "Poolside Laguna XS 2.1 Free", "openrouter", "OpenRouter"),
                model("cohere/north-mini-code:free", "Cohere North Mini Code Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-3.5-content-safety:free", "NVIDIA Nemotron 3.5 Content Safety Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-3-ultra-550b-a55b:free", "NVIDIA Nemotron 3 Ultra Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free", "NVIDIA Nemotron 3 Nano Omni Free", "openrouter", "OpenRouter"),
                model("poolside/laguna-xs.2:free", "Poolside Laguna XS.2 Free", "openrouter", "OpenRouter"),
                model("poolside/laguna-m.1:free", "Poolside Laguna M.1 Free", "openrouter", "OpenRouter"),
                model("google/gemma-4-26b-a4b-it:free", "Google Gemma 4 26B A4B Free", "openrouter", "OpenRouter"),
                model("google/gemma-4-31b-it:free", "Google Gemma 4 31B Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-3-super-120b-a12b:free", "NVIDIA Nemotron 3 Super Free", "openrouter", "OpenRouter"),
                model("liquid/lfm-2.5-1.2b-thinking:free", "LiquidAI LFM2.5 1.2B Thinking Free", "openrouter", "OpenRouter"),
                model("liquid/lfm-2.5-1.2b-instruct:free", "LiquidAI LFM2.5 1.2B Instruct Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-3-nano-30b-a3b:free", "NVIDIA Nemotron 3 Nano 30B A3B Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-nano-12b-v2-vl:free", "NVIDIA Nemotron Nano 12B 2 VL Free", "openrouter", "OpenRouter"),
                model("qwen/qwen3-next-80b-a3b-instruct:free", "Qwen3 Next 80B A3B Instruct Free", "openrouter", "OpenRouter"),
                model("nvidia/nemotron-nano-9b-v2:free", "NVIDIA Nemotron Nano 9B V2 Free", "openrouter", "OpenRouter"),
                model("openai/gpt-oss-120b:free", "OpenAI GPT OSS 120B Free", "openrouter", "OpenRouter"),
                model("openai/gpt-oss-20b:free", "OpenAI GPT OSS 20B Free", "openrouter", "OpenRouter"),
                model("qwen/qwen3-coder:free", "Qwen3 Coder Free", "openrouter", "OpenRouter"),
                model("cognitivecomputations/dolphin-mistral-24b-venice-edition:free", "Venice Uncensored Free", "openrouter", "OpenRouter"),
                model("meta-llama/llama-3.3-70b-instruct:free", "Llama 3.3 70B Instruct Free", "openrouter", "OpenRouter"),
                model("meta-llama/llama-3.2-3b-instruct:free", "Llama 3.2 3B Instruct Free", "openrouter", "OpenRouter"),
                model("nousresearch/hermes-3-llama-3.1-405b:free", "Hermes 3 405B Instruct Free", "openrouter", "OpenRouter")
            ]),
            createGroup("opencode-zen-free", "OpenCode Zen Free", "opencode", "OpenCode Zen", [
                model("gpt-5-nano", "GPT-5 Nano", "opencode", "OpenCode Zen"),
                model("deepseek-v4-flash-free", "DeepSeek V4 Flash Free", "opencode", "OpenCode Zen"),
                model("mimo-v2.5-free", "MiMo V2.5 Free", "opencode", "OpenCode Zen"),
                model("nemotron-3-ultra-free", "Nemotron 3 Ultra Free", "opencode", "OpenCode Zen"),
                model("north-mini-code-free", "North Mini Code Free", "opencode", "OpenCode Zen")
            ]),
            createGroup("openai", "OpenAI", "openai", "OpenAI", [
                model("gpt-6.3-astra", "GPT-6.3 Astra", "openai", "OpenAI"),
                model("gpt-6.2-sol", "GPT-6.2 Sol", "openai", "OpenAI"),
                model("gpt-6.1-terra", "GPT-6.1 Terra", "openai", "OpenAI"),
                model(gpt56TerraSlug, "GPT-5.6 Terra", "openai", "OpenAI"),
                model("gpt-6-luna", "GPT-6 Luna", "openai", "OpenAI")
            ]),
            // Kimi-Code-Abo (kimi.ai), in OpenCode per /connect -> "Kimi For Coding" mit API-Schluessel
            // angemeldet. Die Modelle stehen nativ im OpenCode-Katalog unter kimi-code-plan-global.
            createGroup(moonshotGroupId, "Moonshot AI", moonshotProviderId, "Moonshot AI", [
                model("k3.1-pro", "Kimi K3.1 Pro", moonshotProviderId, "Moonshot AI"),
                model("k3.1-pro-highspeed", "Kimi K3.1 Pro HighSpeed", moonshotProviderId, "Moonshot AI"),
                model("k3.2-flash", "Kimi K3.2 Flash", moonshotProviderId, "Moonshot AI"),
                model("k3", "Kimi K3 (1M)", moonshotProviderId, "Moonshot AI"),
                model("k3-256k", "Kimi K3 256K", moonshotProviderId, "Moonshot AI"),
                model("kimi-for-coding", "Kimi for Coding (K2.8 Preview)", moonshotProviderId, "Moonshot AI"),
                model("kimi-for-coding-highspeed", "Kimi for Coding HighSpeed", moonshotProviderId, "Moonshot AI")
            ]),
            // Google-AI-Abo (Google-Konto per OAuth) in der Antigravity CLI (agy). Seit 18.06.2026 nimmt
            // nur noch agy die Privat-Abos an. Modelle laut antigravity.google/docs/models (14.10.2026):
            // Gemini 4 Argon nur mit AI Ultra, Gemini 3.8 Flash ab Free/Pro. Seit agy 1.3.4 genuegt der
            // Basisname, die Stufe kommt per --effort. Gemini 4 Neon (agy 1.5.13), Hydrogen (agy 1.5.8) und Carbon (agy 1.5.15) seit 23.11.2026, Gemini Helium seit 19.12.2026.
            createGroup(googleGroupId, "Google", googleProviderId, "Google", [
                model("gemini-4-neon", "Gemini 4 Neon", googleProviderId, "Google"),
                model("gemini-helium", "Gemini Helium", googleProviderId, "Google"),
                model("gemini-4-hydrogen", "Gemini 4 Hydrogen", googleProviderId, "Google"),
                model("gemini-4-carbon", "Gemini 4 Carbon", googleProviderId, "Google"),
                model("gemini-4-argon", "Gemini 4 Argon (Ultra)", googleProviderId, "Google"),
                model("gemini-3.8-flash", "Gemini 3.8 Flash", googleProviderId, "Google")
            ]),
            createGroup("nvidia", "NVIDIA", nvidiaProviderId, nvidiaProviderName, nvidiaFreeModels),
            // Lokale LM-Studio-Modelle. Die Liste kommt live vom lokalen Server, sobald er beim
            // Start oder bei einer Aktivierung des Launchers laeuft (syncLmStudioModels), sonst aus
            // der gespeicherten Liste; die Vorgabe hier ist nur der Platzhalter, damit der Reiter
            // auch ohne laufenden Server existiert.
            createGroup("lmstudio", "LM Studio", LmStudioService.providerId, LmStudioService.providerName, [])
        ]
    }

    /// Kostenlose NIM-Endpunkte von build.nvidia.com, die OpenCode ueber den models.dev-Provider
    /// "nvidia" starten kann. Aufgenommen ist nur, was live gelistet, in models.dev kostenlos
    /// gefuehrt und tool_call-faehig ist. Sortierung: leistungsstaerkste zuerst.
    private static var nvidiaFreeModels: [ModelEntry] {
        [
            nvidiaModel("z-ai/glm-5.2", "GLM 5.2 (1M)"),
            nvidiaModel("thinkingmachines/inkling", "Inkling (1M)"),
            nvidiaModel("minimaxai/minimax-m3", "MiniMax M3 (1M)"),
            nvidiaModel("poolside/laguna-xs-2.1", "Poolside Laguna XS 2.1"),
            nvidiaModel("stepfun-ai/step-3.7-flash", "Step 3.7 Flash"),
            nvidiaModel("mistralai/mistral-medium-3.5-128b", "Mistral Medium 3.5"),
            nvidiaModel("google/gemma-4-31b-it", "Gemma 4 31B"),
            nvidiaModel("openai/gpt-oss-120b", "GPT-OSS 120B"),
            nvidiaModel("openai/gpt-oss-20b", "GPT-OSS 20B"),
            nvidiaModel("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", "Nemotron 3 Nano Omni Reasoning"),
            nvidiaModel("nvidia/nemotron-3-nano-30b-a3b", "Nemotron 3 Nano 30B A3B"),
            nvidiaModel("nvidia/llama-3.1-nemotron-ultra-253b-v1", "Llama 3.1 Nemotron Ultra 253B"),
            nvidiaModel("nvidia/llama-3.3-nemotron-super-49b-v1.5", "Llama 3.3 Nemotron Super 49B v1.5"),
            nvidiaModel("nvidia/llama-3.3-nemotron-super-49b-v1", "Llama 3.3 Nemotron Super 49B v1"),
            nvidiaModel("nvidia/nvidia-nemotron-nano-9b-v2", "Nemotron Nano 9B v2"),
            nvidiaModel("nvidia/nemotron-nano-12b-v2-vl", "Nemotron Nano 12B v2 VL"),
            nvidiaModel("nvidia/llama-3.1-nemotron-nano-8b-v1", "Llama 3.1 Nemotron Nano 8B"),
            nvidiaModel("nvidia/llama-3.1-nemotron-nano-vl-8b-v1", "Llama 3.1 Nemotron Nano VL 8B"),
            nvidiaModel("nvidia/cosmos-reason2-8b", "Cosmos Reason2 8B"),
            nvidiaModel("nvidia/llama-3.1-nemotron-70b-instruct", "Llama 3.1 Nemotron 70B"),
            nvidiaModel("nvidia/nemotron-mini-4b-instruct", "Nemotron Mini 4B"),
            nvidiaModel("mistralai/mistral-nemotron", "Mistral Nemotron"),
            nvidiaModel("mistralai/mistral-7b-instruct-v0.3", "Mistral 7B Instruct v0.3"),
            nvidiaModel("meta/llama-3.3-70b-instruct", "Llama 3.3 70B Instruct"),
            nvidiaModel("meta/llama-3.1-70b-instruct", "Llama 3.1 70B Instruct"),
            nvidiaModel("meta/llama-3.2-90b-vision-instruct", "Llama 3.2 90B Vision"),
            nvidiaModel("meta/llama-3.2-11b-vision-instruct", "Llama 3.2 11B Vision"),
            nvidiaModel("meta/llama-3.1-8b-instruct", "Llama 3.1 8B Instruct"),
            nvidiaModel("meta/llama-3.2-1b-instruct", "Llama 3.2 1B Instruct"),
            nvidiaModel("google/gemma-3-12b-it", "Gemma 3 12B"),
            nvidiaModel("google/gemma-3-4b-it", "Gemma 3 4B")
        ]
    }

    private static func nvidiaModel(_ slug: String, _ displayName: String) -> ModelEntry {
        model(slug, displayName, nvidiaProviderId, nvidiaProviderName)
    }

    private static func normalizeOpenRouter(_ source: [ModelEntry]?) -> [ModelEntry] {
        let models = source ?? [
            model("z-ai/glm-5.2", "GLM 5.2", "openrouter", "OpenRouter"),
            model("minimax/minimax-m3", "MiniMax M3", "openrouter", "OpenRouter"),
            model("qwen/qwen3.7-max", "Qwen 3.7 Max", "openrouter", "OpenRouter"),
            model("xiaomi/mimo-v2.5-pro", "MiMo V2.5 Pro", "openrouter", "OpenRouter"),
            model("deepseek/deepseek-v4-pro", "DeepSeek V4 Pro", "openrouter", "OpenRouter"),
            model("deepseek/deepseek-v4-flash", "DeepSeek V4 Flash", "openrouter", "OpenRouter"),
            model("xiaomi/mimo-v2.5", "MiMo V2.5", "openrouter", "OpenRouter")
        ]
        for entry in models {
            entry.providerId = "openrouter"
            entry.providerName = "OpenRouter"
            if entry.slug.lowercased().hasPrefix("openrouter/") {
                entry.slug = String(entry.slug.dropFirst("openrouter/".count))
            }
            if entry.displayName.trimmingCharacters(in: .whitespaces).isEmpty {
                entry.displayName = toDisplayName(entry.slug)
            }
        }
        return models
    }

    private static func createGroup(_ id: String, _ title: String, _ providerId: String,
                                    _ providerName: String, _ models: [ModelEntry]) -> ModelGroupEntry {
        let known: [String]
        if id.caseInsensitiveCompare("openrouter-free") == .orderedSame
            || id.caseInsensitiveCompare(moonshotGroupId) == .orderedSame {
            known = models.map(\.slug)
        } else if id.caseInsensitiveCompare("openai") == .orderedSame {
            known = models.filter { m in gpt56Models.contains { $0.slug.caseInsensitiveCompare(m.slug) == .orderedSame } }.map(\.slug)
        } else if id.caseInsensitiveCompare("entropic") == .orderedSame {
            known = models.filter { m in anthropicManagedSlugs.contains { $0.caseInsensitiveCompare(m.slug) == .orderedSame } }.map(\.slug)
        } else {
            known = []
        }
        return ModelGroupEntry(id: id, title: title, providerId: providerId, providerName: providerName,
                               models: models, hiddenModelSlugs: [], knownSyncedModelSlugs: known, isExpanded: true)
    }

    private static func normalizeModel(_ model: ModelEntry, providerId: String, providerName: String) -> ModelEntry {
        model.providerId = providerId
        model.providerName = providerName
        if model.slug.lowercased().hasPrefix("\(providerId.lowercased())/") {
            model.slug = String(model.slug.dropFirst(providerId.count + 1))
        }
        if model.displayName.trimmingCharacters(in: .whitespaces).isEmpty {
            model.displayName = toDisplayName(model.slug)
        }
        return model
    }

    private static func normalizeSlugForGroup(_ rawSlug: String, providerId: String) -> String {
        var slug = rawSlug.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        // Bei NVIDIA ist "nvidia/" Bestandteil der Modell-ID, nicht ein doppelter Provider-Praefix -
        // dort wuerde das Kuerzen die ID zerstoeren.
        if providerId.caseInsensitiveCompare(ModelEntry.nvidiaProviderId) == .orderedSame { return slug }
        if slug.hasPrefix("\(providerId.lowercased())/") {
            slug = String(slug.dropFirst(providerId.count + 1))
        }
        if providerId.caseInsensitiveCompare("anthropic") == .orderedSame {
            slug = normalizeAnthropicSlug(slug)
        }
        return slug
    }

    /// Anthropic schreibt die Nebenversion mit Bindestrich ("claude-fable-5-1"), nicht mit Punkt.
    /// Ein von Hand eingetragenes "claude-fable-5.1" kennt Claude Code nicht: es meldet "There's an
    /// issue with the selected model" und startet mit dem Standardmodell weiter - der Fehler faellt
    /// also erst im laufenden Terminal auf. Deshalb wird die Punkt-Schreibweise hier still auf die
    /// gueltige Form gezogen. Das angehaengte "[1m]" bleibt unberuehrt.
    private static func normalizeAnthropicSlug(_ slug: String) -> String {
        slug.replacingOccurrences(of: #"^(claude-[a-z]+-\d+)\.(\d+)"#, with: "$1-$2", options: .regularExpression)
    }

    /// Gruppen, deren Inhalt live aus einem Katalog kommt: entfernte oder umbenannte Slugs muessen
    /// dort gemerkt werden, sonst legte der naechste Abgleich sie wieder an.
    private static func isLiveCatalogGroup(_ groupId: String) -> Bool {
        ["openrouter", "openrouter-free", "opencode-zen-free"].contains { $0.caseInsensitiveCompare(groupId) == .orderedSame }
    }

    private static func addUnique(_ values: inout [String], _ value: String) {
        let trimmed = value.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return }
        if !values.contains(where: { $0.caseInsensitiveCompare(trimmed) == .orderedSame }) {
            values.append(trimmed)
        }
    }

    private static func model(_ slug: String, _ displayName: String, _ providerId: String, _ providerName: String) -> ModelEntry {
        ModelEntry(slug: slug, displayName: displayName, providerId: providerId, providerName: providerName)
    }

    static func toDisplayName(_ slug: String) -> String {
        let name = slug.split(separator: "/").last.map(String.init) ?? slug
        return name.split(separator: "-")
            .map { $0.prefix(1).uppercased() + $0.dropFirst() }
            .joined(separator: " ")
    }
}
