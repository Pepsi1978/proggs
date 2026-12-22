import Foundation

/// Startet OpenCode bzw. Claude Code mit einem gewaehlten Modell ueber einen gewaehlten Provider.
/// 1:1-Port von Services/OpenLauncherService.cs.
///
/// Vorgehen (unveraendert gegenueber Windows):
///   1. Globale opencode.jsonc/.json (~/.config/opencode/) BOM-frei einlesen und als JSONNode
///      verarbeiten (JSONC: Kommentare + nachgestellte Kommata erlaubt).
///   2. provider.openrouter.models.<slug>.options.provider.order = [gewaehlter Provider]
///      + allow_fallbacks:false setzen -> OpenCode laeuft exakt ueber den gewaehlten Provider.
///   3. Datei atomar + BOM-frei zurueckschreiben (.bak-Backup).
///   4. `opencode -m <provider>/<slug>` in einem neuen Terminal-Tab starten.
///
/// Plattform-Unterschiede zu Windows:
///   - Startskript ist ein zsh-Skript statt eines PowerShell-Skripts.
///   - Terminal ist Terminal.app (das Standard-Terminal von macOS) statt Windows Terminal.
///   - Prozess-Prioritaet: `renice` statt ProcessPriorityClass.AboveNormal.
final class OpenLauncherService {
    private static let gpt55Slug = "gpt-5.5"
    private static let gpt55FastSlug = "gpt-5.5-fast"
    private static let gpt56SolSlug = "gpt-5.6-sol"
    private static let gpt56SolFastSlug = "gpt-5.6-sol-fast"
    private static let gpt56TerraSlug = "gpt-5.6-terra"
    private static let gpt56TerraFastSlug = "gpt-5.6-terra-fast"
    private static let gpt56LunaSlug = "gpt-5.6-luna"
    private static let gpt56LunaFastSlug = "gpt-5.6-luna-fast"

    /// Kontextlaenge, mit der ein noch nicht geladenes LM-Studio-Modell geladen wird.
    private static let defaultLmStudioContext = LmStudioService.preferredContext

    /// Hebt die Prioritaet der Sitzung an. Windows setzt ProcessPriorityClass.AboveNormal; auf macOS
    /// ist das Gegenstueck ein negativer nice-Wert. Ohne root sind nur Werte >= 0 erlaubt, deshalb
    /// wird der Fehlschlag bewusst geschluckt (`|| true`) - die Sitzung laeuft dann mit
    /// Normalprioritaet weiter, statt am Start zu scheitern.
    private static let processPriorityScript = """
    renice -n -5 -p $$ >/dev/null 2>&1 || true
    """

    /// Entfernt die Umgebung eines uebergeordneten KI-Agenten, bevor eine Sitzung startet.
    ///
    /// Der Launcher erbt die Umgebung des Prozesses, der ihn gestartet hat; wurde er aus einer
    /// Claude-Sitzung heraus gestartet (typisch: der Agent baut den Launcher und startet ihn neu),
    /// reicht er sie an jedes Terminal weiter, das er oeffnet. Folgen in der neuen Sitzung:
    ///   NO_COLOR=1                -> alle Farben aus (weisses statt oranges Logo, blasse Syntax)
    ///   CLAUDE_CODE_CHILD_SESSION -> Sitzung startet als Kind-Sitzung: kein Transcript, dadurch
    ///                                kein ctx-Wert in der Statusline
    /// CLAUDE_CONFIG_DIR bleibt bewusst stehen - das Profil setzt es selbst.
    /// Das CLAUDE*-Muster faengt auch Marker ab, die kuenftige Claude-Versionen neu einfuehren.
    private static let inheritedAgentEnvScrubScript = """
    for staleName in NO_COLOR FORCE_COLOR CLICOLOR CLICOLOR_FORCE AI_AGENT GIT_TERMINAL_PROMPT; do
        unset "$staleName" 2>/dev/null || true
    done
    # Codex-Werkzeugprozesse verwenden TERM=dumb. In einer echten interaktiven Konsole verhindert
    # dieser geerbte Wert die Farberkennung trotz entferntem NO_COLOR.
    if [ "$TERM" = "dumb" ]; then export TERM=xterm-256color; fi
    if [ -z "$COLORTERM" ]; then unset COLORTERM 2>/dev/null || true; fi
    for staleClaude in $(env | sed -n 's/^\\(CLAUDE[A-Za-z0-9_]*\\)=.*/\\1/p'); do
        if [ "$staleClaude" != "CLAUDE_CONFIG_DIR" ]; then
            unset "$staleClaude" 2>/dev/null || true
        fi
    done
    # Geerbte Jarvis-Auftragsnummer (Update-Skript aus einer Jarvis-Sitzung): Mit ihr schwiegen die Profil-Hooks einer
    # lokalen Sitzung, ihre Rückfragen kamen nie in Jarvis an. Ein echter Auftrag setzt sie danach neu.
    unset JARVIS_AUFTRAG_ID JARVIS_CLI JARVIS_ELTERN_PID 2>/dev/null || true
    """

    /// Kuerzt mehrzeilige Secret-Variablen auf ihre erste echte Zeile.
    ///
    /// Die Profile lesen Schluessel gern per `$(cat schluesseldatei)` ein. Enthaelt die Datei einen
    /// Kommentar-Header - bei den Dateien in ~/SK die Regel - steht danach ein mehrzeiliger Wert in
    /// der Umgebung. OpenCode setzt so einen Wert per `{env:...}` woertlich in die opencode.jsonc
    /// ein; der Zeilenumbruch bricht den JSON-String auf, die Datei ist ungueltig und OpenCode
    /// verwirft die GESAMTE Konfiguration - samt des LM-Studio-Providers, den der Launcher gerade
    /// erst geschrieben hat. Sichtbar wird nur "Config file is not valid JSON(C)"; die lokalen
    /// Modelle fehlen dann kommentarlos.
    ///
    /// Deshalb hier direkt nach dem Laden der Profile: jede *_API_KEY/*_TOKEN/*_SECRET-Variable auf
    /// die erste Zeile eindampfen, die kein Kommentar ist. Einzeilige Schluessel bleiben unberuehrt.
    private static let secretEnvSanitizeScript = """
    for secretName in $(env | sed -n 's/^\\([A-Za-z_][A-Za-z0-9_]*\\)=.*/\\1/p'); do
        # Alternation im sed-Ausdruck waere GNU-only und faende auf macOS NICHTS. Deshalb alle
        # Namen holen und hier mit case filtern - das kann jede POSIX-Shell.
        case "$secretName" in
            *_API_KEY|*_APIKEY|*_TOKEN|*_SECRET|*_KEY) ;;
            *) continue ;;
        esac
        eval "secretValue=\\$$secretName"
        # Zeilenzahl statt Zeilenumbruch-Muster: ein literaler Umbruch im case-Muster laesst sich in
        # einem mehrzeiligen Swift-String nicht einruecken und bricht die Uebersetzung.
        secretLines=$(printf '%s' "$secretValue" | wc -l | tr -d ' ')
        if [ "$secretLines" != "0" ]; then
            secretClean=$(printf '%s\\n' "$secretValue" | grep -m1 -E '^[[:space:]]*[^#[:space:]]' | tr -d '[:space:]')
            if [ -n "$secretClean" ]; then
                export "$secretName=$secretClean"
            else
                unset "$secretName" 2>/dev/null || true
            fi
        fi
    done
    """

    /// Laedt die Login-Umgebung nach, damit alle installierten Werkzeuge erreichbar sind. Das
    /// Windows-Gegenstueck liest Machine- und User-PATH aus der Registry; auf macOS uebernehmen das
    /// path_helper und die Shell-Profile. Prozesslokale Eintraege bleiben erhalten.
    private static let persistentPathRefreshScript = """
    if [ -x /usr/libexec/path_helper ]; then
        eval "$(/usr/libexec/path_helper -s)"
    fi
    for profileFile in "$HOME/.zprofile" "$HOME/.zshrc"; do
        [ -f "$profileFile" ] && . "$profileFile" >/dev/null 2>&1
    done
    for extraDir in "$HOME/.local/bin" "$HOME/.bun/bin" "$HOME/.opencode/bin" "$HOME/.cargo/bin" /opt/homebrew/bin /usr/local/bin; do
        case ":$PATH:" in
            *":$extraDir:"*) ;;
            *) [ -d "$extraDir" ] && PATH="$extraDir:$PATH" ;;
        esac
    done
    export PATH
    """

    private static var configDir: String { Paths.openCodeConfigDir }

    /// Shell-Zeilen fuer Jarvis-Auftraege (Codex, Kimi, Antigravity, OpenCode): JARVIS_AUFTRAG_ID fuer jarvis_hook.py melde
    /// bzw. das OpenCode-Plugin, PROMPT = der Auftragstext als erste Nachricht (leer ohne Auftrag).
    static func jarvisScript(initialPromptFile: String?, jarvisAuftragId: String?) -> String {
        """
        JARVISID=\(Shell.singleQuoted(jarvisAuftragId ?? ""))
        if [ -n "$JARVISID" ]; then export JARVIS_AUFTRAG_ID="$JARVISID"; else unset JARVIS_AUFTRAG_ID 2>/dev/null || true; fi
        PROMPTFILE=\(Shell.singleQuoted(initialPromptFile ?? ""))
        PROMPT=""
        if [ -n "$PROMPTFILE" ] && [ -f "$PROMPTFILE" ]; then PROMPT="$(cat "$PROMPTFILE")"; fi
        """
    }

    // ===================== Provider konfigurieren =====================

    /// Schreibt bei OpenRouter die gewaehlte Provider-Order ohne Fallback. Native Direktmodelle
    /// werden ueber ihre unveraenderte OpenCode-Modell-ID gestartet. Gibt den String fuer
    /// `opencode -m` zurueck.
    func configureProvider(model: ModelEntry, chosen: ProviderEntry,
                           allProviders: [ProviderEntry], thinkingLevel rawLevel: String?) throws -> String {
        let modelString = model.modelString
        let thinkingLevel = Self.normalizeThinkingLevel(rawLevel)

        if model.providerId.caseInsensitiveCompare(LmStudioService.providerId) == .orderedSame {
            // Lokales Modell: OpenCode kennt LM Studio nicht von Haus aus. Der Provider-Block
            // (OpenAI-kompatibler Endpunkt auf localhost:1234) wird deshalb hier in die globale
            // Konfig geschrieben. Den Server startet das Startskript des Terminals: ein lms-Aufruf
            // hier koennte LM Studio erst wecken und die Oberflaeche dabei einfrieren. Das Modell
            // selbst laedt LM Studio per JIT-Loading bei der ersten Anfrage.
            let root = Self.readConfig()
            let patched = Self.patchLmStudioModel(root, slug: model.slug, displayName: model.displayName)
            try Self.writeConfig(patched)
            // Das Modell selbst wird NICHT hier geladen: ein 26B-Modell braucht dafuer Minuten und
            // wuerde die Oberflaeche einfrieren, bevor das Terminal ueberhaupt aufgeht. Das Laden
            // mit ausreichend Kontext passiert sichtbar im Startskript des Terminals.
            Logger.shared.info("OpenLauncherService", "configureProvider", "LM-Studio-Modell gesetzt",
                               ["model": modelString])
            return modelString
        }

        if model.providerId.caseInsensitiveCompare("openrouter") != .orderedSame {
            let usesPriorityServiceTier = Self.usesPriorityServiceTier(providerId: model.providerId, slug: model.slug)
            if Self.isGpt56Model(providerId: model.providerId, slug: model.slug) {
                // GPT-5.6 einschliesslich der drei Fast-Varianten ist im OpenCode-Katalog nativ
                // definiert. Eigene model.id/options-Overrides koennen von dieser Definition
                // abweichen; deshalb nur die exakte native Modell-ID an -m weiterreichen.
                let root = Self.readConfig()
                if Self.removeLegacyGpt56Overrides(root) { try Self.writeConfig(root) }
                if let thinkingLevel { Self.patchModelVariantState(modelString: modelString, thinkingLevel: thinkingLevel) }
                Logger.shared.info("OpenLauncherService", "configureProvider", "Natives OpenCode-GPT-5.6-Modell gesetzt", [
                    "model": modelString,
                    "thinkingLevel": thinkingLevel ?? "",
                    "serviceTier": usesPriorityServiceTier ? "priority" : "standard"
                ])
                return modelString
            }

            // Google-Modelle (Gemini 4 Neon, Hydrogen ...) stehen nicht sicher im OpenCode-Katalog: immer eintragen.
            if thinkingLevel != nil || usesPriorityServiceTier
                || model.providerId.caseInsensitiveCompare(ModelRegistry.googleProviderId) == .orderedSame {
                let root = Self.readConfig()
                let patched = Self.patchDirectModel(root, providerId: model.providerId, slug: model.slug,
                                                    displayName: model.displayName)
                // Abgeloeste Modelle (GPT-6.2 Astra -> 6.3 Astra) auch aus der OpenCode-eigenen Modellwahl nehmen.
                _ = Self.removeLegacyGpt56Overrides(patched)
                try Self.writeConfig(patched)
                if let thinkingLevel { Self.patchModelVariantState(modelString: modelString, thinkingLevel: thinkingLevel) }
                Logger.shared.info("OpenLauncherService", "configureProvider", "Direktmodell-Variante gesetzt", [
                    "model": modelString,
                    "thinkingLevel": thinkingLevel ?? "",
                    "serviceTier": usesPriorityServiceTier ? "priority" : ""
                ])
            }
            Logger.shared.info("OpenLauncherService", "configureProvider", "Direktmodell ohne OpenRouter-Routing: \(modelString)")
            return modelString
        }

        do {
            let root = Self.readConfig()
            let patched = Self.patchProvider(root, slug: model.slug, modelDisplayName: model.displayName,
                                             chosen: chosen, thinkingLevel: thinkingLevel)
            try Self.writeConfig(patched)
            Self.patchModelVariantState(modelString: modelString, thinkingLevel: thinkingLevel)
            Logger.shared.info("OpenLauncherService", "configureProvider",
                               "opencode-Konfig gepatched: \(model.slug) via \(chosen.providerName)",
                               ["order": [chosen.providerSlug], "thinkingLevel": thinkingLevel ?? ""])
        } catch {
            Logger.shared.error("OpenLauncherService", "configureProvider", error.localizedDescription,
                                ["slug": model.slug, "providerId": model.providerId, "provider": chosen.providerName])
            throw error
        }

        return modelString
    }

    // ===================== Starten =====================

    /// Startet opencode in einem neuen Terminal-Tab.
    /// Jarvis-Auftraege: [initialPromptFile] geht als erste Nachricht mit (--prompt), [jarvisAuftragId] macht das Plugin
    /// jarvis-auftrag.js aktiv (Rueckfragen, Abschluss, Nachtraege ans Handy), [title] ersetzt den Fenstertitel.
    func launch(modelString: String, workDir: String, thinkingLevel rawLevel: String?,
                profileConfigPath: String, workMode: String, useTmux: Bool = false,
                initialPromptFile: String? = nil, jarvisAuftragId: String? = nil, title customTitle: String? = nil) throws {
        let thinkingLevel = Self.normalizeThinkingLevel(rawLevel)
        do {
            Paths.ensureDirectory(workDir)
            let tabColor = TerminalLauncher.pickOpenCodeColor()
            let title = customTitle ?? (thinkingLevel == nil ? "OpenCode-\(tabColor.name)" : "OpenCode-\(tabColor.name)-\(thinkingLevel!)")
            let script = try Self.buildOpenCodeStartScript(modelString: modelString, workDir: workDir,
                                                           thinkingLevel: thinkingLevel,
                                                           profileConfigPath: profileConfigPath,
                                                           workMode: workMode, tabColor: tabColor, title: title,
                                                           initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId)
            let terminal = try TerminalLauncher.openScript(script, workDir: workDir, useTmux: useTmux)
            Logger.shared.info("OpenLauncherService", "launch", "opencode gestartet (\(terminal))",
                               ["modelString": modelString, "workDir": workDir,
                                "thinkingLevel": thinkingLevel ?? "", "tabColor": tabColor.name])
        } catch {
            Logger.shared.error("OpenLauncherService", "launch", error.localizedDescription,
                                ["modelString": modelString, "workDir": workDir])
            throw error
        }
    }

    /// Startet Claude Code mit gewaehltem Modell und Effort.
    /// - Parameter claudeConfigDir: Config-Ordner des gewaehlten Profils
    ///   (Profiles/ClaudeCodeMac/<id>) -> CLAUDE_CONFIG_DIR. Standard/Strikt tragen versionierte
    ///   skills/rules/agents/commands, Minimal ist regelfrei (Skills per Symlink).
    func launchClaudeCode(modelId: String, workDir: String, effortLevel rawEffort: String?,
                          claudeConfigDir: String?, useTmux: Bool = false, remoteControlName: String? = nil,
                          initialPromptFile: String? = nil, jarvisAuftragId: String? = nil) throws {
        let effortLevel = Self.normalizeThinkingLevel(rawEffort)
        do {
            Paths.ensureDirectory(workDir)
            let tabColor = TerminalLauncher.pickClaudeColor()
            let title = Self.buildClaudeCodeTitle(colorName: tabColor.name, effortLevel: effortLevel)
            let script = try Self.buildClaudeCodeStartScript(modelId: modelId, workDir: workDir,
                                                             effortLevel: effortLevel, colorName: tabColor.name,
                                                             claudeConfigDir: claudeConfigDir,
                                                             tabColor: tabColor, title: remoteControlName ?? title,
                                                             remoteControlName: remoteControlName,
                                                             initialPromptFile: initialPromptFile,
                                                             jarvisAuftragId: jarvisAuftragId)
            let terminal = try TerminalLauncher.openScript(script, workDir: workDir, useTmux: useTmux)
            Logger.shared.info("OpenLauncherService", "launchClaudeCode", "Claude Code gestartet (\(terminal))",
                               ["modelId": modelId, "workDir": workDir,
                                "effortLevel": effortLevel ?? "", "tabColor": tabColor.name])
        } catch {
            Logger.shared.error("OpenLauncherService", "launchClaudeCode", error.localizedDescription,
                                ["modelId": modelId, "workDir": workDir])
            throw error
        }
    }

    /// Gegenstueck zu PrepareClaudeCodeTerminalCommand (Windows): erzeugt das Startskript fuer ein
    /// bereits offenes Terminal (z. B. im Codex-Terminal) und liefert den einzufuegenden Befehl.
    /// tmux hält die profilierte Claude-Sitzung am Leben, auch wenn das Terminal geschlossen wird.
    func prepareClaudeCodeTerminalCommand(modelId: String, workDir: String, effortLevel rawEffort: String?,
                                          claudeConfigDir: String?) throws -> String {
        let effortLevel = Self.normalizeThinkingLevel(rawEffort)
        guard let tmux = Shell.which("tmux") else {
            throw LauncherError.message("tmux ist nicht installiert. Bitte zuerst mit Homebrew installieren: brew install tmux")
        }
        Paths.ensureDirectory(workDir)
        let script = try Self.buildClaudeCodeStartScript(modelId: modelId, workDir: workDir,
                                                         effortLevel: effortLevel, colorName: "",
                                                         claudeConfigDir: claudeConfigDir,
                                                         tabColor: nil, title: nil, embeddedTerminal: true)
        // Eine neue Launcher-Auswahl bekommt eine neue Sitzung. Nur derselbe kopierte Befehl
        // darf wieder an seine bestehende Sitzung anhängen, ohne deren Auswahl zu verändern.
        let session = "claude-codex-" + UUID().uuidString.lowercased()
        return Self.claudeTmuxCommand(tmuxPath: tmux, session: session, workDir: workDir, scriptPath: script)
    }

    static func claudeTmuxCommand(tmuxPath: String, session: String, workDir: String, scriptPath: String) -> String {
        TerminalLauncher.tmuxCommand(tmuxPath: tmuxPath, session: session, workDir: workDir, scriptPath: scriptPath)
    }

    /// Startet das eigenstaendige Codex CLI (OpenAI) statt OpenCode in einem neuen Terminal-Tab.
    /// Die Profilregeln stehen bereits in der AGENTS.md des Arbeitsverzeichnisses
    /// (InstructionProfileService.activateCodexProjectAgents).
    func launchCodexCli(model: ModelEntry, workDir: String, effortLevel rawEffort: String?, codexHome: String, useTmux: Bool = false,
                        initialPromptFile: String? = nil, jarvisAuftragId: String? = nil, title customTitle: String? = nil) throws {
        let (slug, serviceTier) = Self.resolveCodexModelSlug(model.slug)
        let effort = Self.normalizeCodexEffort(rawEffort)
        do {
            Paths.ensureDirectory(workDir)
            let tabColor = TerminalLauncher.pickCodexColor()
            let title = customTitle ?? (effort == nil ? "Codex-\(tabColor.name)" : "Codex-\(tabColor.name)-\(effort!)")
            let script = try Self.buildCodexStartScript(slug: slug, workDir: workDir, effort: effort,
                                                        serviceTier: serviceTier, codexHome: codexHome,
                                                        tabColor: tabColor, title: title,
                                                        initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId)
            let terminal = try TerminalLauncher.openScript(script, workDir: workDir, useTmux: useTmux)
            Logger.shared.info("OpenLauncherService", "launchCodexCli", "Codex CLI gestartet (\(terminal))",
                               ["slug": slug, "workDir": workDir, "effort": effort ?? "",
                                "serviceTier": serviceTier ?? "", "tabColor": tabColor.name])
        } catch {
            Logger.shared.error("OpenLauncherService", "launchCodexCli", error.localizedDescription,
                                ["slug": model.slug, "workDir": workDir])
            throw error
        }
    }

    /// Startet das originale Kimi Code CLI (Moonshot AI, ~/.kimi-code/bin/kimi) mit dem gewaehlten
    /// Kimi-Code-Modell. Das Profil steht wie bei Codex in der AGENTS.md des Arbeitsverzeichnisses.
    /// Angemeldet ist das CLI selbst (kimi login ueber kimi.ai). Die Effort-Stufe kennt das CLI
    /// nicht als Schalter: sie wird in ~/.kimi-code/config.toml gesetzt ([thinking] effort und
    /// default_effort des Modells), der Rest der Datei bleibt unveraendert.
    func launchKimiCli(model: ModelEntry, workDir: String, effortLevel rawEffort: String?, useTmux: Bool = false,
                       initialPromptFile: String? = nil, jarvisAuftragId: String? = nil, title customTitle: String? = nil) throws {
        var effort = rawEffort?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let e = effort, !["low", "high", "max"].contains(e) { effort = nil }
        let alias = "kimi-code/\(model.slug)"
        do {
            if let effort { Self.setKimiEffort(alias: alias, effort: effort) }
            Paths.ensureDirectory(workDir)
            let tabColor = TerminalLauncher.pickCodexColor()
            let title = customTitle ?? (effort == nil ? "Kimi-\(tabColor.name)" : "Kimi-\(tabColor.name)-\(effort!)")
            let script = try Self.buildKimiStartScript(alias: alias, workDir: workDir, tabColor: tabColor, title: title,
                                                       initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId)
            let terminal = try TerminalLauncher.openScript(script, workDir: workDir, useTmux: useTmux)
            Logger.shared.info("OpenLauncherService", "launchKimiCli", "Kimi Code CLI gestartet (\(terminal))",
                               ["alias": alias, "workDir": workDir, "effort": effort ?? "", "tabColor": tabColor.name])
        } catch {
            Logger.shared.error("OpenLauncherService", "launchKimiCli", error.localizedDescription,
                                ["slug": model.slug, "workDir": workDir])
            throw error
        }
    }

    /// Setzt in ~/.kimi-code/config.toml nur die Zeilen "effort" unter [thinking] und
    /// "default_effort" unter [models."<alias>"]. Alles andere (auch die Anmeldedaten-Verweise)
    /// bleibt Byte fuer Byte stehen; der Dateiinhalt wird nie protokolliert.
    private static func setKimiEffort(alias: String, effort: String) {
        let path = (Paths.home as NSString).appendingPathComponent(".kimi-code/config.toml")
        guard let text = try? String(contentsOfFile: path, encoding: .utf8) else { return }
        var lines = text.components(separatedBy: "\n")
        var section = ""
        var changed = false
        for i in lines.indices {
            let trimmed = lines[i].trimmingCharacters(in: .whitespaces)
            if trimmed.hasPrefix("[") { section = trimmed; continue }
            let key = trimmed.split(separator: "=", maxSplits: 1).first.map { $0.trimmingCharacters(in: .whitespaces) } ?? ""
            if (section == "[thinking]" && key == "effort") || (section == "[models.\"\(alias)\"]" && key == "default_effort") {
                let updated = "\(key) = \"\(effort)\""
                if lines[i] != updated { lines[i] = updated; changed = true }
            }
        }
        if changed { _ = Paths.writeAtomic(lines.joined(separator: "\n"), to: path) }
    }

    /// Temp-Script fuer den Kimi-Start. --auto (Never Ask): Kimi fragt nie nach, alle Aktionen und
    /// Entscheidungen laufen automatisch. Beendet sich Kimi direkt nach dem Oeffnen sofort (Terminal noch
    /// nicht bereit), folgen bis zu zwei weitere Versuche; jedes Ende landet im Launcher-Log.
    private static func buildKimiStartScript(alias: String, workDir: String, tabColor: TerminalTabColor, title: String,
                                             initialPromptFile: String? = nil, jarvisAuftragId: String? = nil) throws -> String {
        let tempScript = (Paths.tempDir as NSString)
            .appendingPathComponent("openlauncher-kimi-cli-\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()).sh")
        let script = """
        #!/bin/zsh
        # Von OpenLauncher (macOS) erzeugtes Startskript. Loescht sich am Ende selbst.
        SELF=\(Shell.singleQuoted(tempScript))
        cleanup() { rm -f "$SELF" 2>/dev/null || true; }
        trap cleanup EXIT INT TERM

        \(processPriorityScript)
        \(tabColor.tabColorScript)
        printf '\\033]0;\(title)\\a'

        cd \(Shell.singleQuoted(workDir)) || exit 1

        # Login-Umgebung laden, damit kimi (~/.kimi-code/bin) erreichbar ist.
        \(persistentPathRefreshScript)
        export PATH="$HOME/.kimi-code/bin:$PATH"
        # Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
        \(inheritedAgentEnvScrubScript)
        \(jarvisScript(initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId))

        AGENTSFILE=\(Shell.singleQuoted((workDir as NSString).appendingPathComponent("AGENTS.md")))
        if [ -f "$AGENTSFILE" ]; then
            printf '\\033[90m[OpenLauncher] Profil-AGENTS.md aktiv: %s\\033[0m\\n' "$(head -1 "$AGENTSFILE")"
        else
            printf '\\033[33m[OpenLauncher] Achtung: keine AGENTS.md im Arbeitsverzeichnis - Kimi startet ohne Profil.\\033[0m\\n'
        fi

        KIMI="$(command -v kimi || echo "$HOME/.kimi-code/bin/kimi")"
        LOGFILE=\(Shell.singleQuoted(Logger.shared.logPath))
        ALIAS=\(Shell.singleQuoted(alias))
        # Jarvis-Auftrag: Kimi kennt keine erste Nachricht fuer die TUI, nur -p (ein Durchlauf ohne Rueckfragen). Danach
        # geht dieselbe Sitzung interaktiv weiter (-c), damit Frank am Mac nachschauen kann.
        kimiResume=()
        if [ -n "$PROMPT" ]; then
            # Ohne --auto: -p laeuft ohnehin ohne Rueckfragen, und Kimi 2.4 bricht bei beiden zusammen sofort ab.
            # tee liest die Sitzungskennung mit: -c naehme die neueste Sitzung im Ordner, also womoeglich die eines parallelen Auftrags.
            promptAusgabe="$(mktemp)"
            "$KIMI" -m "$ALIAS" -p "$PROMPT" 2>&1 | tee "$promptAusgabe"
            promptExit=${PIPESTATUS[0]}
            promptSitzung="$(tail -20 "$promptAusgabe" | sed -n 's/.*kimi -r \\([^[:space:]]*\\).*/\\1/p' | tail -1)"
            rm -f "$promptAusgabe"
            if [ "$promptExit" = 0 ]; then
                if [ -n "$promptSitzung" ]; then kimiResume=(-S "$promptSitzung"); else kimiResume=(-c); fi
            elif [ -n "${JARVIS_AUFTRAG_ID:-}" ]; then
                python3 "$HOME/proggs/Jarvis/werkzeuge/pc-bruecke/jarvis_hook.py" melde fehler "Kimi konnte den Auftrag nicht ausfuehren (Exit-Code $promptExit), er ist nicht erledigt. Bitte am Mac nachsehen, vielleicht fehlt die Anmeldung."
            fi
        fi
        attempt=0
        while true; do
            attempt=$((attempt + 1))
            started=$(date +%s)
            "$KIMI" --auto -m "$ALIAS" "${kimiResume[@]}"
            kimiExit=$?
            seconds=$(( $(date +%s) - started ))
            quick=0; [ "$seconds" -lt 5 ] && quick=1
            level=INFO; [ "$quick" = 1 -o "$kimiExit" != 0 ] && level=WARN
            msg='Kimi Code CLI beendet'; [ "$quick" = 1 ] && msg='Kimi Code CLI hat sich sofort beendet'
            # Jedes Kimi-Ende ins Launcher-Log, damit ein Sofort-Beenden spaeter zuzuordnen ist.
            printf '{"ts":"%s","level":"%s","module":"KimiStartScript","fn":"KimiExit","msg":"%s","ctx":{"alias":"%s","attempt":%d,"exitCode":%d,"seconds":%d}}\\n' \\
                "$(date '+%Y-%m-%dT%H:%M:%S')" "$level" "$msg" "$ALIAS" "$attempt" "$kimiExit" "$seconds" >> "$LOGFILE" 2>/dev/null
            if [ "$quick" = 1 ] && [ "$attempt" -lt 3 ]; then
                printf '\\033[33m[OpenLauncher] Kimi hat sich sofort beendet (Exit %d) - neuer Versuch %d/3 ...\\033[0m\\n' "$kimiExit" $((attempt + 1))
                sleep 1
                continue
            fi
            break
        done
        if [ "$kimiExit" != 0 ]; then
            printf '\\033[33m[OpenLauncher] Kimi beendet mit Exit-Code %d.\\033[0m\\n' "$kimiExit"
        fi

        # Tab offen lassen (Gegenstueck zu -NoExit unter Windows).
        cleanup
        trap - EXIT INT TERM
        exec /bin/zsh -l
        """
        guard Paths.writeAtomic(script, to: tempScript) else {
            throw LauncherError.message("Startskript konnte nicht geschrieben werden: \(tempScript)")
        }
        return tempScript
    }

    /// Startet die Antigravity CLI (Google, agy) mit dem gewaehlten Gemini-Modell. Nur sie bedient seit
    /// 18.06.2026 das private Google-AI-Abo (Pro/Ultra) per Google-Anmeldung; die Gemini CLI lehnt
    /// "Login with Google" fuer Privatkonten ab. Angemeldet ist agy selbst (Browser-OAuth beim ersten
    /// Start). agy liest die AGENTS.md des Arbeitsverzeichnisses, dort stehen Profil und Modus wie bei
    /// Codex/Kimi. Modell und Denkstufe gehen als Schalter mit (--model, --effort), ~/.gemini bleibt
    /// unberuehrt.
    func launchAntigravityCli(model: ModelEntry, workDir: String, effortLevel rawEffort: String?, useTmux: Bool = false,
                              initialPromptFile: String? = nil, jarvisAuftragId: String? = nil, title customTitle: String? = nil) throws {
        var effort = rawEffort?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if let e = effort, !["low", "medium", "high", "xhigh", "max"].contains(e) { effort = nil }
        let slug = model.slug.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            Paths.ensureDirectory(workDir)
            let tabColor = TerminalLauncher.pickCodexColor()
            let title = customTitle ?? (effort == nil ? "Agy-\(tabColor.name)" : "Agy-\(tabColor.name)-\(effort!)")
            let script = try Self.buildAntigravityStartScript(slug: slug, effort: effort, workDir: workDir,
                                                              tabColor: tabColor, title: title,
                                                              initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId)
            let terminal = try TerminalLauncher.openScript(script, workDir: workDir, useTmux: useTmux)
            Logger.shared.info("OpenLauncherService", "launchAntigravityCli", "Antigravity CLI gestartet (\(terminal))",
                               ["slug": slug, "workDir": workDir, "effort": effort ?? "", "tabColor": tabColor.name])
        } catch {
            Logger.shared.error("OpenLauncherService", "launchAntigravityCli", error.localizedDescription,
                                ["slug": model.slug, "workDir": workDir])
            throw error
        }
    }

    /// Temp-Script fuer den agy-Start. --dangerously-skip-permissions: agy fragt nie nach, alle
    /// Werkzeugaufrufe laufen automatisch (wie Kimi --auto). Fehlt agy, installiert das Skript es mit
    /// dem offiziellen Installer nach.
    private static func buildAntigravityStartScript(slug: String, effort: String?, workDir: String,
                                                    tabColor: TerminalTabColor, title: String,
                                                    initialPromptFile: String? = nil, jarvisAuftragId: String? = nil) throws -> String {
        let tempScript = (Paths.tempDir as NSString)
            .appendingPathComponent("openlauncher-agy-cli-\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()).sh")
        let effortArgs = effort.map { "--effort \(Shell.singleQuoted($0)) " } ?? ""
        let script = """
        #!/bin/zsh
        # Von OpenLauncher (macOS) erzeugtes Startskript. Loescht sich am Ende selbst.
        SELF=\(Shell.singleQuoted(tempScript))
        cleanup() { rm -f "$SELF" 2>/dev/null || true; }
        trap cleanup EXIT INT TERM

        \(processPriorityScript)
        \(tabColor.tabColorScript)
        printf '\\033]0;\(title)\\a'

        cd \(Shell.singleQuoted(workDir)) || exit 1

        # Login-Umgebung laden, damit agy (~/.local/bin, ~/.agy/bin) erreichbar ist.
        \(persistentPathRefreshScript)
        export PATH="$HOME/.local/bin:$HOME/.agy/bin:$PATH"
        # Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
        \(inheritedAgentEnvScrubScript)
        # Ein API-Schluessel in der Umgebung wuerde die Abo-Anmeldung ueberstimmen.
        unset GEMINI_API_KEY
        \(jarvisScript(initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId))

        AGENTSFILE=\(Shell.singleQuoted((workDir as NSString).appendingPathComponent("AGENTS.md")))
        if [ -f "$AGENTSFILE" ]; then
            printf '\\033[90m[OpenLauncher] Profil-AGENTS.md aktiv: %s\\033[0m\\n' "$(head -1 "$AGENTSFILE")"
        else
            printf '\\033[33m[OpenLauncher] Achtung: keine AGENTS.md im Arbeitsverzeichnis - agy startet ohne Profil.\\033[0m\\n'
        fi

        AGY="$(command -v agy)"
        if [ -z "$AGY" ]; then
            printf '\\033[33m[OpenLauncher] Antigravity CLI fehlt - wird installiert (antigravity.google/cli/install.sh) ...\\033[0m\\n'
            curl -fsSL https://antigravity.google/cli/install.sh | bash
            hash -r
            AGY="$(command -v agy)"
        fi
        if [ -z "$AGY" ]; then
            printf '\\033[31m[OpenLauncher] Antigravity CLI nicht gefunden. Bitte die Installation von antigravity.google/cli ausfuehren.\\033[0m\\n'
        else
            # Statusline und Berechtigungen in ~/.gemini/antigravity-cli/settings.json sicherstellen
            AGY_SETTINGS="$HOME/.gemini/antigravity-cli/settings.json"
            mkdir -p "$(dirname "$AGY_SETTINGS")" 2>/dev/null
            [ -f "$AGY_SETTINGS" ] || echo '{}' > "$AGY_SETTINGS"
            if command -v jq >/dev/null 2>&1; then
                jq '.toolPermission = (.toolPermission // "always-proceed") | .statusLine = {"type": "command", "command": "bash ~/proggs/claude-code-setup/hooks/statusline.sh", "enabled": true}' "$AGY_SETTINGS" > "$AGY_SETTINGS.tmp" 2>/dev/null && mv -f "$AGY_SETTINGS.tmp" "$AGY_SETTINGS" 2>/dev/null || rm -f "$AGY_SETTINGS.tmp" 2>/dev/null
            fi
            LOGFILE=\(Shell.singleQuoted(Logger.shared.logPath))
            MODEL=\(Shell.singleQuoted(slug))
            started=$(date +%s)
            # Jarvis-Auftrag als erste Nachricht (-i: interaktiv mit Startnachricht).
            agyPrompt=()
            if [ -n "$PROMPT" ]; then agyPrompt=(-i "$PROMPT"); fi
            "$AGY" --model "$MODEL" \(effortArgs)--dangerously-skip-permissions "${agyPrompt[@]}"
            agyExit=$?
            seconds=$(( $(date +%s) - started ))
            level=INFO; [ "$agyExit" != 0 ] && level=WARN
            # Jedes agy-Ende ins Launcher-Log, damit ein Sofort-Beenden spaeter zuzuordnen ist.
            printf '{"ts":"%s","level":"%s","module":"AntigravityStartScript","fn":"AgyExit","msg":"Antigravity CLI beendet","ctx":{"model":"%s","exitCode":%d,"seconds":%d}}\\n' \\
                "$(date '+%Y-%m-%dT%H:%M:%S')" "$level" "$MODEL" "$agyExit" "$seconds" >> "$LOGFILE" 2>/dev/null
            if [ "$agyExit" != 0 ]; then
                printf '\\033[33m[OpenLauncher] agy beendet mit Exit-Code %d. Verfuegbare Modelle deines Abos: agy models\\033[0m\\n' "$agyExit"
            fi
        fi

        # Tab offen lassen (Gegenstueck zu -NoExit unter Windows).
        cleanup
        trap - EXIT INT TERM
        exec /bin/zsh -l
        """
        guard Paths.writeAtomic(script, to: tempScript) else {
            throw LauncherError.message("Startskript konnte nicht geschrieben werden: \(tempScript)")
        }
        return tempScript
    }

    /// Die "-fast"-Eintraege sind in OpenCode eigene Modelle, im Codex-Katalog dagegen nur eine
    /// Geschwindigkeitsstufe desselben Modells (service_tier "priority").
    private static func resolveCodexModelSlug(_ slug: String) -> (String, String?) {
        let normalized = slug.trimmingCharacters(in: .whitespacesAndNewlines)
        if normalized.lowercased().hasSuffix("-fast") {
            return (String(normalized.dropLast("-fast".count)), "priority")
        }
        return (normalized, nil)
    }

    /// Codex kennt nur low/medium/high/xhigh/max/ultra als model_reasoning_effort. "none" und
    /// "minimal" werden weggelassen - dann gilt der Standardwert des Modells.
    private static func normalizeCodexEffort(_ effortLevel: String?) -> String? {
        guard let normalized = normalizeThinkingLevel(effortLevel),
              ["low", "medium", "high", "xhigh", "max", "ultra"].contains(normalized) else { return nil }
        return normalized
    }

    /// Wichtige Schalter:
    ///   -C <workDir>                  Arbeitswurzel = Projektordner, dort liegt die Profil-AGENTS.md.
    ///   -c project_doc_max_bytes=...  Codex schneidet Projekt-Dokumente sonst bei 32 KiB ab; der
    ///                                 Modus-Prompt steht am ENDE und fiele als Erstes weg.
    ///   --dangerously-bypass-approvals-and-sandbox  Gegenstueck zu Claudes --dangerously-skip-permissions.
    private static func buildCodexStartScript(slug: String, workDir: String, effort: String?, serviceTier: String?,
                                              codexHome: String, tabColor: TerminalTabColor, title: String,
                                              initialPromptFile: String? = nil, jarvisAuftragId: String? = nil) throws -> String {
        let tempScript = (Paths.tempDir as NSString)
            .appendingPathComponent("openlauncher-codex-cli-\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()).sh")
        let script = """
        #!/bin/zsh
        # Von OpenLauncher (macOS) erzeugtes Startskript. Loescht sich am Ende selbst.
        SELF=\(Shell.singleQuoted(tempScript))
        cleanup() { rm -f "$SELF" 2>/dev/null || true; }
        trap cleanup EXIT INT TERM

        \(processPriorityScript)
        \(tabColor.tabColorScript)
        printf '\\033]0;\(title)\\a'

        cd \(Shell.singleQuoted(workDir)) || exit 1

        # Login-Umgebung laden, damit codex erreichbar ist.
        \(persistentPathRefreshScript)
        # Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
        \(inheritedAgentEnvScrubScript)

        # Eigenes Codex-Zuhause: keine globale AGENTS.md, keine Plugins, keine MCP-Server, keine Hooks.
        export CODEX_HOME=\(Shell.singleQuoted(codexHome))
        \(jarvisScript(initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId))

        codexArgs=(--dangerously-bypass-approvals-and-sandbox -C \(Shell.singleQuoted(workDir)) -m \(Shell.singleQuoted(slug)) -c 'project_doc_max_bytes=1048576')
        EFFORT=\(Shell.singleQuoted(effort ?? ""))
        if [ -n "$EFFORT" ]; then
            codexArgs+=(-c 'model_reasoning_effort="'"$EFFORT"'"')
        fi
        SERVICETIER=\(Shell.singleQuoted(serviceTier ?? ""))
        if [ -n "$SERVICETIER" ]; then
            codexArgs+=(-c 'service_tier="'"$SERVICETIER"'"')
        fi

        AGENTSFILE=\(Shell.singleQuoted((workDir as NSString).appendingPathComponent("AGENTS.md")))
        if [ -f "$AGENTSFILE" ]; then
            printf '\\033[90m[OpenLauncher] Profil-AGENTS.md aktiv: %s\\033[0m\\n' "$(head -1 "$AGENTSFILE")"
        else
            printf '\\033[33m[OpenLauncher] Achtung: keine AGENTS.md im Arbeitsverzeichnis - Codex startet ohne Profil.\\033[0m\\n'
        fi

        # Jarvis-Auftrag als erste Nachricht.
        if [ -n "$PROMPT" ]; then codexArgs+=("$PROMPT"); fi
        codex "${codexArgs[@]}"

        # Tab offen lassen (Gegenstueck zu -NoExit unter Windows).
        cleanup
        trap - EXIT INT TERM
        exec /bin/zsh -l
        """
        guard Paths.writeAtomic(script, to: tempScript) else {
            throw LauncherError.message("Startskript konnte nicht geschrieben werden: \(tempScript)")
        }
        return tempScript
    }

    // ===================== Startskripte =====================

    static func buildClaudeCodeStartScript(modelId: String, workDir: String, effortLevel: String?,
                                                   colorName: String, claudeConfigDir: String?,
                                                   tabColor: TerminalTabColor?, title: String?,
                                                   embeddedTerminal: Bool = false, remoteControlName: String? = nil,
                                                   initialPromptFile: String? = nil, jarvisAuftragId: String? = nil) throws -> String {
        let tempScript = (Paths.tempDir as NSString)
            .appendingPathComponent("openlauncher-claude-code-\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()).sh")
        let tempSettings = try buildClaudeCodeSessionSettings(modelId: modelId, effortLevel: effortLevel,
                                                              jarvisHooks: !(jarvisAuftragId ?? "").isEmpty)

        let script = """
        #!/bin/zsh
        # Von OpenLauncher (macOS) erzeugtes Startskript. Loescht sich am Ende selbst.
        SELF=\(Shell.singleQuoted(tempScript))
        SETTINGS=\(Shell.singleQuoted(tempSettings))
        cleanup() { rm -f "$SELF" "$SETTINGS" 2>/dev/null || true; }
        trap cleanup EXIT INT TERM

        \(embeddedTerminal ? "" : processPriorityScript)
        \(tabColor?.tabColorScript ?? "")
        \(title.map { "printf '\\033]0;\($0)\\a'" } ?? "")

        cd \(Shell.singleQuoted(workDir)) || exit 1

        # Login-Umgebung laden, damit alle installierten Werkzeuge erreichbar sind.
        \(persistentPathRefreshScript)

        # Geerbte Agenten-Umgebung entfernen -- vor dem Profil, damit das Profil gesetzte Werte behaelt.
        \(inheritedAgentEnvScrubScript)
        # Mehrzeilige Schluessel aus den Profilen entschaerfen.
        \(secretEnvSanitizeScript)

        # Jedes Profil hat seinen eigenen Config-Ordner (CLAUDE_CONFIG_DIR) im Repo. Standard/Strikt
        # tragen versionierte skills/rules/agents/commands; Minimal ist regelfrei (Skills per Symlink).
        CLAUDE_PROFILE_DIR=\(Shell.singleQuoted(claudeConfigDir ?? ""))
        if [ -n "$CLAUDE_PROFILE_DIR" ]; then
            mkdir -p "$CLAUDE_PROFILE_DIR"
            export CLAUDE_CONFIG_DIR="$CLAUDE_PROFILE_DIR"
        fi

        # Anmeldung in dieses Profil spiegeln, BEVOR Claude startet. Claude Code legt den Login je
        # CLAUDE_CONFIG_DIR getrennt im Schluesselbund ab -- ohne diesen Abgleich verlangt jedes
        # Profil beim ersten Start (und nach jedem Profilwechsel) eine neue Anmeldung. Der Abgleich
        # schreibt nur dort, wo gar kein oder ein voellig abgelaufener Login liegt.
        LOGIN_SYNC="$HOME/proggs/OpenLauncher/Profiles/hooks/claude-login-sync.py"
        if [ -f "$LOGIN_SYNC" ]; then
            python3 "$LOGIN_SYNC" --startup >/dev/null 2>&1 || true
        fi

        claudeArgs=(--dangerously-skip-permissions --settings "$SETTINGS" --model \(Shell.singleQuoted(modelId)))
        EFFORT=\(Shell.singleQuoted(effortLevel ?? ""))
        if [ -n "$EFFORT" ]; then
            # --effort NUR als Startwert; NIEMALS CLAUDE_CODE_EFFORT_LEVEL setzen. Die Umgebungsvariable
            # ueberstimmt den /effort-Befehl zur Laufzeit, sodass jede Aenderung still zurueckspringt.
            claudeArgs+=(--effort "$EFFORT")
        fi
        # Jarvis-Auftrag: Die Hooks dieser Sitzung (siehe buildClaudeCodeSessionSettings) melden nur mit dieser Nummer.
        JARVIS_ID=\(Shell.singleQuoted(jarvisAuftragId ?? ""))
        if [ -n "$JARVIS_ID" ]; then export JARVIS_AUFTRAG_ID="$JARVIS_ID"; fi
        REMOTE_NAME=\(Shell.singleQuoted(remoteControlName ?? ""))
        if [ -n "$REMOTE_NAME" ]; then claudeArgs+=(--remote-control "$REMOTE_NAME"); fi
        PROMPT_FILE=\(Shell.singleQuoted(initialPromptFile ?? ""))
        if [ -n "$PROMPT_FILE" ]; then
            # Jarvis-Auftrag: Er ist die erste Nachricht (es gibt nur eine), die Tab-Farbe setzt das Terminal selbst.
            claudeArgs+=("$(cat "$PROMPT_FILE")")
        fi
        \(embeddedTerminal || initialPromptFile != nil ? "" : """
        COLORNAME=\(Shell.singleQuoted(colorName))
        if [ -n "$COLORNAME" ]; then
            claudeArgs+=("/color $COLORNAME")
        else
            claudeArgs+=("/color")
        fi
        """)

        claude "${claudeArgs[@]}"

        # Tab offen lassen (Gegenstueck zu -NoExit unter Windows) und Temp-Dateien vorher raeumen.
        # Im vorhandenen Terminal kehrt der Kindprozess stattdessen einfach in dessen Shell zurueck.
        cleanup
        trap - EXIT INT TERM
        \(embeddedTerminal ? "" : "exec /bin/zsh -l")
        """
        guard Paths.writeAtomic(script, to: tempScript) else {
            throw LauncherError.message("Startskript konnte nicht geschrieben werden: \(tempScript)")
        }
        return tempScript
    }

    private static func buildClaudeCodeSessionSettings(modelId: String, effortLevel: String?, jarvisHooks: Bool = false) throws -> String {
        let tempSettings = (Paths.tempDir as NSString)
            .appendingPathComponent("openlauncher-claude-settings-\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()).json")
        let root = JSONNode.object()
        root["model"] = .string(modelId)
        if let effortLevel, isPersistableClaudeEffort(effortLevel) {
            root["effortLevel"] = .string(effortLevel)
        }
        // LEEREN, nicht setzen: ~/proggs/.claude/settings.json pinnt CLAUDE_CODE_EFFORT_LEVEL=high für Cloud-Sitzungen. Das
        // gälte auch hier und überstimmte --effort und /effort. Leer = nicht gesetzt ("auto" ignoriert dagegen die Auswahl).
        let env = JSONNode.object()
        env["CLAUDE_CODE_EFFORT_LEVEL"] = .string("")
        root["env"] = env
        if jarvisHooks { root["hooks"] = jarvisHooksNode() }
        guard Paths.writeAtomic(root.serialized(), to: tempSettings) else {
            throw LauncherError.message("Sitzungs-Settings konnten nicht geschrieben werden: \(tempSettings)")
        }
        return tempSettings
    }

    /// Hooks nur für Sitzungen eines Jarvis-Programmierauftrags (Jarvis/werkzeuge/pc-bruecke/jarvis_hook.py), 1:1 wie
    /// OpenLauncherService.JarvisHooks() unter Windows: Fortschritt, Rückfragen (AskUserQuestion) und freie Fragen am Zugende
    /// gehen in den Jarvis-Chat. Der Hook prüft zusätzlich JARVIS_AUFTRAG_ID und tut ohne sie nichts. Frage und Stop warten
    /// bis zu zehn Minuten auf Franks Antwort; der Warter (asyncRewake) stellt Nachträge zu genau diesem Auftrag zu.
    private static func jarvisHooksNode() -> JSONNode {
        let skript = (Paths.home as NSString).appendingPathComponent("proggs/Jarvis/werkzeuge/pc-bruecke/jarvis_hook.py")
        // async: Fortschritt läuft im Hintergrund und hält die Sitzung nie auf; Frage und Stop müssen auf die Antwort warten.
        func eintrag(_ matcher: String?, _ art: String, _ timeout: Int, imHintergrund: Bool = false) -> JSONNode {
            let hook = JSONNode.object()
            hook["type"] = .string("command")
            hook["command"] = .string("python3 \"\(skript)\" \(art)")
            hook["timeout"] = .number(Double(timeout))
            if imHintergrund { hook["async"] = .bool(true) }
            let e = JSONNode.object()
            e["hooks"] = .array([hook])
            if let matcher { e["matcher"] = .string(matcher) }
            return e
        }
        // Nachträge zum Auftrag: wartet im Hintergrund am Relay (höchstens 12 h, einer je Auftrag) und weckt die Sitzung mit
        // Exit 2, auch wenn sie gerade nichts tut. Beim Start und nach jedem Zug neu, falls der vorige schon geweckt hat.
        func warter() -> JSONNode {
            let hook = JSONNode.object()
            hook["type"] = .string("command")
            hook["command"] = .string("python3 \"\(skript)\" warte")
            hook["timeout"] = .number(43200)
            hook["asyncRewake"] = .bool(true)
            hook["rewakeSummary"] = .string("Nachtrag von Frank über Jarvis")
            let e = JSONNode.object()
            e["hooks"] = .array([hook])
            return e
        }
        let root = JSONNode.object()
        // Alle Werkzeuge: Der Hook liest dabei die neuen Zwischentexte der KI aus dem Transkript und meldet Advisor, Skills, Agenten.
        root["PostToolUse"] = .array([eintrag("*", "post", 15, imHintergrund: true)])
        root["PostToolUseFailure"] = .array([eintrag("Bash|PowerShell", "post", 15, imHintergrund: true)])
        // Rückfragen exakt auf AskUserQuestion (ein Platzhalter mit updatedInput zerstört die Frage, #29530); dazu ein
        // Lebenszeichen für die drehende Anzeige in Jarvis, async und ohne Ausgabe.
        root["PreToolUse"] = .array([eintrag("AskUserQuestion", "frage", 660), eintrag("*", "puls", 10, imHintergrund: true)])
        root["Stop"] = .array([eintrag(nil, "stop", 660), warter()])
        // Endet ein Zug an einem API-Fehler („Login expired“, Limit), kommt statt Stop dieser Hook: Jarvis zeigt den Auftrag gesperrt.
        root["StopFailure"] = .array([eintrag(nil, "fehlschlag", 30)])
        root["SessionStart"] = .array([warter()])
        return root
    }

    private static func isPersistableClaudeEffort(_ effortLevel: String?) -> Bool {
        ["low", "medium", "high", "xhigh"].contains(effortLevel ?? "")
    }

    private static func buildClaudeCodeTitle(colorName: String, effortLevel: String?) -> String {
        effortLevel == nil ? "Claude-\(colorName)" : "Claude-\(colorName)-\(effortLevel!)"
    }

    static func buildOpenCodeStartScript(modelString: String, workDir: String, thinkingLevel: String?,
                                                  profileConfigPath: String, workMode: String,
                                                  tabColor: TerminalTabColor, title: String,
                                                  initialPromptFile: String? = nil, jarvisAuftragId: String? = nil) throws -> String {
        let executable = resolveOpenCodeExecutable()
        // configureProvider legt die gewaehlte Startstufe bereits im nativen Varianten-Zustand von
        // OpenCode ab. Ein zweiter, prozesslokaler --variant-Override wuerde mit Ctrl+T konkurrieren,
        // das der alleinige Besitzer der Varianten-Wechsel innerhalb einer Sitzung bleiben muss.

        // Fuer ALLE OpenCode-Profile: nur den CLAUDE.md-Prompt-Fallback abschalten, damit OpenCode
        // ausschliesslich die Profil-AGENTS.md als Regelquelle nutzt. NICHT der komplette Schalter
        // OPENCODE_DISABLE_CLAUDE_CODE -- der wuerde auch die .claude-Skills (~/.claude/skills) und
        // die uebrige .claude-Kompatibilitaet deaktivieren. Mit _PROMPT bleiben Skills UND MCP aktiv.
        let separator = modelString.firstIndex(of: "/")
        let launcherProvider = separator.map { String(modelString[modelString.startIndex..<$0]) } ?? ""
        let launcherSlug = separator.map { String(modelString[modelString.index(after: $0)...]) } ?? modelString
        let launcherServiceTier = usesPriorityServiceTier(providerId: launcherProvider, slug: launcherSlug) ? "priority" : "standard"

        let tempScript = (Paths.tempDir as NSString)
            .appendingPathComponent("openlauncher-opencode-run-\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()).sh")

        // stderr MUSS in eine prozesseigene Datei umgeleitet werden: unbehandelte Bun/Effect-Fehler
        // im TUI-Hauptthread schreiben rohe Stacktraces auf stderr - dasselbe TTY, auf dem die TUI
        // rendert. Fremde Bytes zerstoeren das diff-gerenderte Bild bis zum naechsten Vollaufbau
        // (bugs/opencode/opencode-cli.md #14a). stdout/stdin bleiben auf der Konsole, damit TUI,
        // Maus und Eingaben funktionieren. Leere Protokolle werden geloescht, nicht leere gemeldet.
        let script = """
        #!/bin/zsh
        # Von OpenLauncher (macOS) erzeugtes Startskript. Loescht sich am Ende selbst.
        SELF=\(Shell.singleQuoted(tempScript))
        cleanup() { rm -f "$SELF" 2>/dev/null || true; }
        trap cleanup EXIT INT TERM

        \(processPriorityScript)
        \(tabColor.tabColorScript)
        printf '\\033]0;\(title)\\a'

        cd \(Shell.singleQuoted(workDir)) || exit 1

        # Login-Umgebung laden, damit alle installierten Werkzeuge erreichbar sind.
        \(persistentPathRefreshScript)
        # Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
        \(inheritedAgentEnvScrubScript)
        # Mehrzeilige Schluessel aus den Profilen entschaerfen, sonst zerlegt {env:...} die Konfig.
        \(secretEnvSanitizeScript)
        \(buildNvidiaKeyScript(modelString: modelString))
        \(buildLmStudioPreloadScript(modelString: modelString))
        export OPENCODE_CONFIG=\(Shell.singleQuoted(profileConfigPath))
        export OPENLAUNCHER_MODEL=\(Shell.singleQuoted(modelString))
        export OPENLAUNCHER_SOURCE='OpenLauncher'
        export OPENLAUNCHER_SERVICE_TIER=\(Shell.singleQuoted(launcherServiceTier))
        export OPENLAUNCHER_WORK_MODE=\(Shell.singleQuoted(workMode))
        export OPENCODE_DISABLE_CLAUDE_CODE_PROMPT='1'
        \(jarvisScript(initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId))

        stderrDir="$HOME/.local/share/opencode/log/stderr"
        mkdir -p "$stderrDir" 2>/dev/null || stderrDir="$TMPDIR"
        if [ -d "$stderrDir" ]; then
            find "$stderrDir" -maxdepth 1 -name 'opencode-stderr-*.log' -size 0 -delete 2>/dev/null || true
            oldNonEmpty=$(find "$stderrDir" -maxdepth 1 -name 'opencode-stderr-*.log' -size +0 2>/dev/null | wc -l | tr -d ' ')
            if [ "$oldNonEmpty" -gt 0 ] 2>/dev/null; then
                newest=$(ls -t "$stderrDir"/opencode-stderr-*.log 2>/dev/null | head -1)
                printf '\\033[33m[stderr-Waechter] %s Fehlerprotokoll(e) frueherer OpenCode-Laeufe - neuestes: %s\\033[0m\\n' "$oldNonEmpty" "$newest"
                head -2 "$newest" 2>/dev/null | sed 's/^/  /'
            fi
        else
            stderrDir="$TMPDIR"
        fi
        stderrLog="$stderrDir/opencode-stderr-$(date +%Y%m%d-%H%M%S)-$$.log"

        if [ -n "$PROMPT" ]; then
            \(Shell.singleQuoted(executable)) -m \(Shell.singleQuoted(modelString)) --prompt "$PROMPT" 2>"$stderrLog"
        else
            \(Shell.singleQuoted(executable)) -m \(Shell.singleQuoted(modelString)) 2>"$stderrLog"
        fi

        if [ -f "$stderrLog" ]; then
            if [ -s "$stderrLog" ]; then
                printf '\\033[33m[stderr-Waechter] Dieser Lauf hatte Fehlerausgaben: %s\\033[0m\\n' "$stderrLog"
            else
                rm -f "$stderrLog" 2>/dev/null || true
            fi
        fi

        # Tab offen lassen (Gegenstueck zu -NoExit unter Windows).
        cleanup
        trap - EXIT INT TERM
        exec /bin/zsh -l
        """
        guard Paths.writeAtomic(script, to: tempScript) else {
            throw LauncherError.message("Startskript konnte nicht geschrieben werden: \(tempScript)")
        }
        return tempScript
    }

    /// Sorgt im Terminal-Fenster dafuer, dass ein lokales LM-Studio-Modell mit agent-tauglichem
    /// Kontext geladen ist, bevor OpenCode startet. Sichtbar statt im UI-Thread: das Laden eines
    /// grossen Modells dauert Minuten. Fuer alle anderen Provider ist das Ergebnis leer.
    ///
    /// Reicht der geladene Kontext (mindestens `minimumAgentContext`), bleibt das Modell
    /// unangetastet - die Ladeeinstellung in LM Studio gehoert dem Benutzer.
    ///
    /// Ist er zu klein, wird neu geladen. Das ist der Unterschied zur frueheren Fassung, die nur
    /// einen Hinweis ausgab: LM Studio laedt ein Modell per JIT mit seiner Vorgabe (oft 4096
    /// Tokens), OpenCode braucht mit abgeschalteten externen Skills rund 7500 - die erste Anfrage
    /// scheiterte dann mit "The number of tokens to keep from the initial prompt is greater than
    /// the context length".
    ///
    /// Neu geladen wird aber NUR, wenn LM Studio vorher per `--estimate-only` bestaetigt, dass der
    /// groessere Ladevorgang die Speicher-Schutzschranken passiert. Ohne diese Vorpruefung wuerde
    /// ein Entladen auf Rechnern mit knappem Speicher in "insufficient system resources" enden -
    /// das Modell waere weg und kaeme nicht zurueck (Funktionalitaets-Erhaltungspflicht). Scheitert
    /// ein Neuladen trotzdem, wird der vorherige Ladezustand wiederhergestellt. Bleibt am Ende zu
    /// wenig Kontext, sagt das Skript das im Klartext samt Auswegen - statt OpenCode in einen
    /// kryptischen Serverfehler laufen zu lassen.
    private static func buildLmStudioPreloadScript(modelString: String) -> String {
        let prefix = "\(LmStudioService.providerId)/"
        guard modelString.lowercased().hasPrefix(prefix) else { return "" }
        let modelId = String(modelString.dropFirst(prefix.count))

        return """
        # Die rund 70 externen Skills aus ~/.claude/skills werden mit ihrer kompletten Beschreibung in
        # JEDE Anfrage eingebettet und kosten gemessene ~14000 Token. Bei Cloud-Modellen faellt das kaum
        # auf: dort liegt der Block im Prompt-Cache und das Fenster ist 200k oder groesser. Ein lokales
        # Modell hat weder Cache noch Platz. Prozess-lokale Variable, sie gilt nur fuer dieses Terminal.
        export OPENCODE_DISABLE_EXTERNAL_SKILLS='1'
        LMS="$HOME/.lmstudio/bin/lms"
        if [ -x "$LMS" ]; then
            LMSMODEL=\(Shell.singleQuoted(modelId))
            LMSMINCTX=\(LmStudioService.minimumAgentContext)
            LMSWANTCTX=\(LmStudioService.preferredContext)
            LMSPY="${TMPDIR:-/tmp}/openlauncher-lmstudio-$$.py"
            # Hilfsskript einmal ablegen: liest den Zustand aus der lms-CLI und traegt den echten
            # Kontext in die opencode-Konfig ein. Als Datei statt als python3 -c, damit die
            # Anfuehrungszeichen nicht zwischen zsh, Swift und Python zerrieben werden.
            cat > "$LMSPY" <<'PYEOF'
        import json, sys

        BACKSLASH = chr(92)
        NEWLINE = chr(10)
        BOM = chr(65279)


        def strip_jsonc(raw):
            \"\"\"Kommentare und nachgestellte Kommata entfernen - aber NUR ausserhalb von
            Zeichenketten. Eine naive Regex auf '//' zerschlaegt sonst jede URL in der Konfig
            (etwa den $schema-Eintrag) und der Parse scheitert immer.\"\"\"
            out = []
            i = 0
            n = len(raw)
            in_str = False
            while i < n:
                c = raw[i]
                if in_str:
                    out.append(c)
                    if c == BACKSLASH and i + 1 < n:
                        out.append(raw[i + 1])
                        i += 2
                        continue
                    if c == '"':
                        in_str = False
                    i += 1
                    continue
                if c == '"':
                    in_str = True
                    out.append(c)
                    i += 1
                    continue
                if c == '/' and i + 1 < n and raw[i + 1] == '/':
                    while i < n and raw[i] != NEWLINE:
                        i += 1
                    continue
                if c == '/' and i + 1 < n and raw[i + 1] == '*':
                    i += 2
                    while i + 1 < n and not (raw[i] == '*' and raw[i + 1] == '/'):
                        i += 1
                    i += 2
                    continue
                out.append(c)
                i += 1

            text = ''.join(out)
            cleaned = []
            j = 0
            m = len(text)
            in_str = False
            while j < m:
                ch = text[j]
                if in_str:
                    cleaned.append(ch)
                    if ch == BACKSLASH and j + 1 < m:
                        cleaned.append(text[j + 1])
                        j += 2
                        continue
                    if ch == '"':
                        in_str = False
                    j += 1
                    continue
                if ch == '"':
                    in_str = True
                    cleaned.append(ch)
                    j += 1
                    continue
                if ch == ',':
                    k = j + 1
                    while k < m and text[k].isspace():
                        k += 1
                    if k < m and (text[k] == '}' or text[k] == ']'):
                        j += 1
                        continue
                cleaned.append(ch)
                j += 1
            return ''.join(cleaned)


        def entries():
            try:
                data = json.load(sys.stdin)
            except Exception:
                return []
            return data if isinstance(data, list) else []


        def find(items, target):
            low = target.lower()
            for e in items:
                for key in ('identifier', 'modelKey', 'indexedModelIdentifier', 'path'):
                    value = e.get(key)
                    if isinstance(value, str) and value.lower() == low:
                        return e
            return None


        def number(entry, key):
            try:
                return int(entry.get(key) or 0)
            except Exception:
                return 0


        mode = sys.argv[1]

        if mode == 'ctx':
            # stdin: Ausgabe von "lms ps --json" -> "<geladen> <maximum>"
            e = find(entries(), sys.argv[2]) or {}
            print('%d %d' % (number(e, 'contextLength'), number(e, 'maxContextLength')))
        elif mode == 'max':
            # stdin: Ausgabe von "lms ls --json" -> Maximalkontext des Modells
            e = find(entries(), sys.argv[2]) or {}
            print('%d' % number(e, 'maxContextLength'))
        elif mode == 'fmt':
            # stdin: Ausgabe von "lms ls --json" -> Dateiformat des Modells. safetensors bedeutet
            # MLX-Laufzeit; die nimmt --context-length nicht an.
            e = find(entries(), sys.argv[2]) or {}
            print(str(e.get('format') or ''))
        elif mode == 'others':
            # stdin: Ausgabe von "lms ps --json" -> alle geladenen Modelle AUSSER dem Ziel. Ihr
            # belegter Speicher ist der haeufigste Grund, warum ein Ladeversuch an den
            # Schutzschranken scheitert, obwohl das Zielmodell allein bequem passen wuerde.
            target = sys.argv[2].lower()
            for e in entries():
                key = e.get('identifier') or e.get('modelKey')
                if isinstance(key, str) and key.lower() != target:
                    print(key)
        elif mode == 'alt':
            # stdin: Ausgabe von "lms ls --json" -> andere Quantisierungen DESSELBEN Modells,
            # kleinste zuerst. Zwei Herausgeber liefern denselben Modellnamen in sehr
            # unterschiedlicher Groesse (unsloth/qwen3.8-27b 10,9 GB vs. qwen/qwen3.8-27b 16,1 GB);
            # passt die gewaehlte nicht in den Speicher, ist die kleinere Schwester der Ausweg.
            target = sys.argv[2]
            base = target.split('/')[-1].lower()
            found = []
            for e in entries():
                key = e.get('modelKey')
                if not isinstance(key, str) or key.lower() == target.lower():
                    continue
                if key.split('/')[-1].lower() != base:
                    continue
                if e.get('type') not in (None, 'llm'):
                    continue
                found.append((number(e, 'sizeBytes'), key, str(e.get('format') or '?')))
            for size, key, fmt in sorted(found):
                print('%s %.1f %s' % (key, size / 1e9, fmt))
        elif mode == 'patch':
            path, model, ctx = sys.argv[2], sys.argv[3], int(sys.argv[4])
            raw = open(path, encoding='utf-8').read()
            if raw[:1] == BOM:
                raw = raw[1:]
            try:
                cfg = json.loads(raw)
            except Exception:
                cfg = json.loads(strip_jsonc(raw))
            entry = cfg.get('provider', {}).get('lmstudio', {}).get('models', {}).get(model)
            if entry is None:
                sys.exit(0)
            limit = entry.setdefault('limit', {})
            if limit.get('context') != ctx:
                limit['context'] = ctx
                limit['output'] = min(8192, max(2048, ctx // 8))
                open(path, 'w', encoding='utf-8').write(json.dumps(cfg, indent=2, ensure_ascii=False) + NEWLINE)
                print('Kontextfenster aus LM Studio uebernommen: %d Tokens.' % ctx)
        PYEOF

            "$LMS" server start >/dev/null 2>&1

            # Liest den Ladezustand: LOADEDCTX = wie in LM Studio geladen, MAXCTX = Obergrenze
            # dieses Modells. Gemessen am 2026-08-27: LM Studio teilt das geladene Fenster NICHT auf
            # die parallelen Slots auf (parallel 4, 16384 Tokens, Prompt mit 9123 Tokens laeuft
            # durch) - der gemeldete Wert gilt jeder Anfrage in voller Hoehe.
            lmsState() {
                LMSINFO=$("$LMS" ps --json 2>/dev/null | python3 "$LMSPY" ctx "$LMSMODEL" 2>/dev/null)
                case "$LMSINFO" in
                    *' '*) : ;;
                    *) LMSINFO='0 0' ;;
                esac
                LOADEDCTX=${LMSINFO%% *}
                MAXCTX=${LMSINFO##* }
                [ "$LOADEDCTX" -ge 0 ] 2>/dev/null || LOADEDCTX=0
                [ "$MAXCTX" -ge 0 ] 2>/dev/null || MAXCTX=0
            }

            # Andere geladene Modelle belegen denselben Speicher. Bleiben sie liegen, scheitert
            # der Ladeversuch an den Schutzschranken, obwohl das gewuenschte Modell allein bequem
            # passen wuerde - gemessen am 2026-08-28: qwen3.8-27b@iq1_m lag mit 7,66 GB geladen,
            # das gewuenschte iq3_xxs braucht 11,05 GB, zusammen sprengt das die 24 GB.
            lmsFreeOthers() {
                LMSOTHERS=$("$LMS" ps --json 2>/dev/null | python3 "$LMSPY" others "$LMSMODEL" 2>/dev/null)
                [ -n "$LMSOTHERS" ] || return 0
                printf '%s\n' "$LMSOTHERS" | while IFS= read -r LMSOTHER; do
                    [ -n "$LMSOTHER" ] || continue
                    printf '\033[90mGebe Speicher frei: %s wird entladen.\033[0m\n' "$LMSOTHER"
                    "$LMS" unload "$LMSOTHER" >/dev/null 2>&1 || true
                done
            }

            # Vorpruefung: wuerde ein Ladeversuch an den Speicher-Schutzschranken von LM Studio
            # scheitern? Ohne diese Frage wuerde ein Entladen auf knappem Speicher das Modell
            # unwiederbringlich abraeumen. Unbekannte Antwort gilt als "versuchen" - eine geaenderte
            # Formulierung darf nie einen Ladevorgang blockieren, der funktionieren wuerde.
            lmsCanLoad() {
                LMSESTIMATE=$("$LMS" load "$LMSMODEL" --context-length "$1" -y --estimate-only 2>&1)
                case "$LMSESTIMATE" in
                    *'will fail to load'*) return 1 ;;
                    *) return 0 ;;
                esac
            }

            # Laedt mit absteigenden Kontextgroessen, bis eine sitzt. Die Schaetzung darf einen
            # Versuch nur dann verhindern, wenn gerade etwas Funktionierendes geladen ist
            # (LMSRISKY=0) - dann waere ein gescheitertes Neuladen ein Rueckschritt. Ist nichts
            # geladen (LMSRISKY=1), wird trotz negativer Schaetzung geladen: sie ist messbar zu
            # pessimistisch (geschaetzt 20,97 GiB, tatsaechlich belegt 14,98 GiB), und verlieren
            # kann man dabei nichts.
            lmsLoadLadder() {
                for LMSWANT in "$@"; do
                    [ "$LMSWANT" -gt 0 ] 2>/dev/null || continue
                    if [ "$LMSRISKY" != "1" ] && ! lmsCanLoad "$LMSWANT"; then
                        printf '\\033[33m%s Tokens passen laut LM Studio nicht in den Speicher dieses Rechners.\\033[0m\\n' "$LMSWANT"
                        continue
                    fi
                    printf '\\033[36mLade lokales Modell %s mit %s Tokens Kontext - das kann einige Minuten dauern ...\\033[0m\\n' "$LMSMODEL" "$LMSWANT"
                    if "$LMS" load "$LMSMODEL" --context-length "$LMSWANT" -y; then
                        lmsState
                        if [ "$LOADEDCTX" -gt 0 ] 2>/dev/null; then
                            # Nachpruefen, ob die Kontextlaenge ueberhaupt angekommen ist. Die
                            # MLX-Laufzeit (Modelle im Format safetensors) ignoriert
                            # --context-length stillschweigend und bleibt bei 4096 - gemessen mit
                            # 8192, 16384 und 65536, "lms ps" meldet jedes Mal 4096, und der
                            # Server lehnt jeden groesseren Prompt ab.
                            if [ "$LOADEDCTX" -lt "$LMSWANT" ] 2>/dev/null && [ "$LOADEDCTX" -lt "$LMSMINCTX" ] 2>/dev/null; then
                                printf '\\033[33mLM Studio hat %s Tokens angefordert bekommen, meldet aber %s - die Laufzeit dieses Modells ignoriert die Kontextlaenge.\\033[0m\\n' "$LMSWANT" "$LOADEDCTX"
                                LMSIGNORED=1
                                return 1
                            fi
                            return 0
                        fi
                    fi
                done
                lmsState
                [ "$LOADEDCTX" -gt 0 ] 2>/dev/null
            }

            LMSIGNORED=0
            LMSFORMAT=$("$LMS" ls --json 2>/dev/null | python3 "$LMSPY" fmt "$LMSMODEL" 2>/dev/null)
            lmsState

            # Zielgroesse: Wunschwert, gedeckelt auf den Maximalkontext dieses Modells.
            if [ "$MAXCTX" -le 0 ] 2>/dev/null; then
                MAXCTX=$("$LMS" ls --json 2>/dev/null | python3 "$LMSPY" max "$LMSMODEL" 2>/dev/null)
                [ -z "$MAXCTX" ] && MAXCTX=0
            fi
            LMSTARGET=$LMSWANTCTX
            if [ "$MAXCTX" -gt 0 ] 2>/dev/null && [ "$MAXCTX" -lt "$LMSTARGET" ] 2>/dev/null; then
                LMSTARGET=$MAXCTX
            fi

            if [ "$LOADEDCTX" -le 0 ] 2>/dev/null; then
                # Nicht geladen: selbst laden. Hier ist nichts zu verlieren, also auch gegen eine
                # negative Schaetzung versuchen. Vorher aber den Speicher raeumen, den ein anderes
                # Modell aus einer frueheren Sitzung noch haelt.
                lmsFreeOthers
                LMSRISKY=1
                lmsLoadLadder "$LMSTARGET" "$LMSMINCTX" || true
            elif [ "$LOADEDCTX" -lt "$LMSMINCTX" ] 2>/dev/null; then
                # Geladen, aber zu klein fuer OpenCode. Neu laden - aber nur, wenn LM Studio den
                # groesseren Ladevorgang vorher als machbar bestaetigt. Sonst bleibt alles, wie es
                # ist: ein entladenes Modell, das nicht zurueckkommt, waere schlimmer als ein zu
                # kleines Fenster.
                printf '\\033[33m%s ist in LM Studio mit nur %s Tokens Kontext geladen.\\033[0m\\n' "$LMSMODEL" "$LOADEDCTX"
                printf '\\033[33mOpenCode braucht mit abgeschalteten externen Skills rund 7500 Tokens - damit bricht die erste Anfrage ab.\\033[0m\\n'

                lmsFreeOthers
                LMSRISKY=0
                if lmsCanLoad "$LMSTARGET" || lmsCanLoad "$LMSMINCTX"; then
                    LMSOLDCTX=$LOADEDCTX
                    printf '\\033[36mDas Modell wird deshalb mit groesserem Kontext neu geladen.\\033[0m\\n'
                    "$LMS" unload "$LMSMODEL" >/dev/null 2>&1
                    if ! lmsLoadLadder "$LMSTARGET" "$LMSMINCTX"; then
                        printf '\\033[33mNeuladen fehlgeschlagen - der vorherige Ladezustand wird wiederhergestellt.\\033[0m\\n'
                        "$LMS" load "$LMSMODEL" --context-length "$LMSOLDCTX" -y >/dev/null 2>&1 || true
                        lmsState
                    fi
                else
                    printf '\\033[33mEin groesserer Ladevorgang passt nicht in den Speicher dieses Rechners - das Modell bleibt unangetastet.\\033[0m\\n'
                fi
            fi

            if [ "$LOADEDCTX" -ge "$LMSMINCTX" ] 2>/dev/null; then
                printf '\\033[90mLokales Modell %s ist mit %s Tokens Kontext geladen.\\033[0m\\n' "$LMSMODEL" "$LOADEDCTX"
            else
                # Klartext statt eines kryptischen LM-Studio-Fehlers bei der ersten Anfrage.
                if [ "$LMSIGNORED" = "1" ]; then
                    printf '\\033[31mACHTUNG: %s bleibt bei %s Tokens Kontext, egal welcher Wert angefordert wird.\\033[0m\\n' "$LMSMODEL" "$LOADEDCTX"
                    printf '\\033[33mDas ist eine Eigenheit der MLX-Laufzeit (Modelle im Format "safetensors"): sie nimmt --context-length nicht an. GGUF-Modelle tun es.\\033[0m\\n'
                elif [ "$LOADEDCTX" -le 0 ] 2>/dev/null; then
                    printf '\\033[31mACHTUNG: %s ist nicht geladen und passt mit agent-tauglichem Kontext nicht in den Speicher dieses Rechners.\\033[0m\\n' "$LMSMODEL"
                else
                    printf '\\033[31mACHTUNG: %s hat nur %s Tokens Kontext - OpenCode braucht mindestens %s.\\033[0m\\n' "$LMSMODEL" "$LOADEDCTX" "$LMSMINCTX"
                fi
                printf '\\033[33mDie erste Anfrage bricht damit ab ("The number of tokens to keep from the initial prompt is greater than the context length"). Auswege:\\033[0m\\n'

                # Konkret statt allgemein: gibt es dasselbe Modell in einer sparsameren Quantisierung,
                # und passt die in den Speicher? Dann wird sie namentlich genannt.
                LMSALT=""
                while IFS=' ' read -r LMSALTKEY LMSALTGB LMSALTFMT; do
                    [ -n "$LMSALTKEY" ] || continue
                    # safetensors ueberspringen - dieselbe MLX-Laufzeit, dieselbe Sackgasse.
                    [ "$LMSALTFMT" = "safetensors" ] && continue
                    LMSESTIMATE=$("$LMS" load "$LMSALTKEY" --context-length "$LMSMINCTX" -y --estimate-only 2>&1)
                    case "$LMSESTIMATE" in
                        *'will fail to load'*) continue ;;
                    esac
                    LMSALT="$LMSALTKEY"
                    LMSALTSIZE="$LMSALTGB"
                    break
                done <<ALTEOF
        $("$LMS" ls --json 2>/dev/null | python3 "$LMSPY" alt "$LMSMODEL" 2>/dev/null)
        ALTEOF

                if [ -n "$LMSALT" ]; then
                    printf '\\033[32m  1) Dieselbe Modellfamilie laeuft als %s (%s GB, GGUF) - im Launcher steht der Herausgeber am Namen.\\033[0m\\n' "$LMSALT" "$LMSALTSIZE"
                else
                    printf '\\033[36m  1) Eine sparsamere Variante desselben Modells waehlen - im Launcher steht der Herausgeber am Namen (z.B. unsloth statt qwen).\\033[0m\\n'
                fi
                printf '\\033[36m  2) Ein kleineres Modell waehlen.\\033[0m\\n'
                if [ "$LMSFORMAT" = "safetensors" ]; then
                    printf '\\033[36m  3) Die Speicher-Schutzschranken zu lockern hilft hier NICHT: dieses Modell laeuft auf der MLX-Laufzeit und bleibt auch dann bei seiner festen Kontextlaenge (gemessen 4096 Tokens).\\033[0m\\n'
                else
                    printf '\\033[36m  3) In LM Studio unter Einstellungen die Speicher-Schutzschranken lockern (ihre Schaetzung ist messbar zu pessimistisch), dann:  lms load %s --context-length %s -y\\033[0m\\n' "$LMSMODEL" "$LMSMINCTX"
                fi

                # Anhalten. Ohne diesen Halt scrollt die Warnung sofort hinter der startenden TUI
                # weg, und der Benutzer sieht nur noch den rohen Serverfehler von LM Studio.
                printf '\\033[33m\\nWeiter mit Eingabetaste (die Sitzung bricht dann voraussichtlich ab) - oder dieses Fenster schliessen und im Launcher ein anderes Modell waehlen.\\033[0m\\n'
                read -r _ < /dev/tty || true
            fi

            # Das Kontextfenster in der opencode-Konfig muss exakt der Ladeeinstellung in LM Studio
            # entsprechen. Steht dort mehr, schickt OpenCode einen Prompt, den LM Studio ablehnt;
            # steht dort weniger, meldet OpenCode sofort einen fast vollen Kontext und komprimiert
            # endlos im Kreis.
            if [ "$LOADEDCTX" -gt 0 ] 2>/dev/null; then
                CFGPATH="$HOME/.config/opencode/opencode.jsonc"
                [ -f "$CFGPATH" ] || CFGPATH="$HOME/.config/opencode/opencode.json"
                if [ -f "$CFGPATH" ]; then
                    python3 "$LMSPY" patch "$CFGPATH" "$LMSMODEL" "$LOADEDCTX" || printf '\\033[33mKontextfenster konnte nicht in die opencode-Konfig geschrieben werden.\\033[0m\\n'
                fi
            fi

            rm -f "$LMSPY" 2>/dev/null || true
        fi
        """
    }

    /// Stellt den NVIDIA-Schluessel fuer eine NVIDIA-Sitzung bereit. OpenCode kennt den
    /// models.dev-Provider "nvidia" nur, wenn NVIDIA_API_KEY in der Umgebung steht - ohne ihn taucht
    /// kein einziges nvidia/-Modell auf und der Start scheitert am unbekannten Provider.
    /// Der Schluessel liegt ausschliesslich in $HOME/SK/NvidiaDev/.env (Poka-Yoke: Secrets nie im
    /// Repo). Das Startskript liest ihn ZUR LAUFZEIT selbst, statt ihn hier einzusetzen - so steht er
    /// auch nicht im Temp-Skript. Fuer alle anderen Provider bleibt der Block leer.
    private static func buildNvidiaKeyScript(modelString: String) -> String {
        guard modelString.lowercased().hasPrefix("\(ModelEntry.nvidiaProviderId)/") else { return "" }
        return """
        NVIDIA_ENV_FILE="$HOME/SK/NvidiaDev/.env"
        if [ -f "$NVIDIA_ENV_FILE" ]; then
            while IFS= read -r nvidiaLine; do
                case "$nvidiaLine" in
                    *NVIDIA_API_KEY*=*)
                        nvidiaValue="${nvidiaLine#*=}"
                        nvidiaValue="${nvidiaValue%\\\"}"; nvidiaValue="${nvidiaValue#\\\"}"
                        nvidiaValue="${nvidiaValue%\\'}"; nvidiaValue="${nvidiaValue#\\'}"
                        export NVIDIA_API_KEY="$nvidiaValue"
                        ;;
                esac
            done < "$NVIDIA_ENV_FILE"
        fi
        if [ -z "$NVIDIA_API_KEY" ]; then
            printf '\\033[31m[NVIDIA] Kein Schluessel in %s gefunden - OpenCode kennt den Provider "nvidia" dann nicht.\\033[0m\\n' "$NVIDIA_ENV_FILE"
        fi
        """
    }

    /// Sucht die zu verwendende opencode-Binaerdatei. Windows nutzt den Mousefix-Build; auf macOS
    /// gibt es den nicht, deshalb Reihenfolge: Mousefix-Zeiger (falls doch vorhanden) ->
    /// ~/.opencode/bin/opencode -> PATH.
    private static func resolveOpenCodeExecutable() -> String {
        let root = (Paths.home as NSString).appendingPathComponent(".local/share/opencode-mousefix")
        for pointerName in ["current.json", "current.json.bak"] {
            let pointerPath = (root as NSString).appendingPathComponent(pointerName)
            guard let data = FileManager.default.contents(atPath: pointerPath),
                  let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { continue }
            for entryName in ["active", "previous"] {
                guard let entry = json[entryName] as? [String: Any],
                      let relative = entry["relativeExe"] as? String,
                      !relative.trimmingCharacters(in: .whitespaces).isEmpty else { continue }
                let fullRoot = (root as NSString).standardizingPath + "/"
                let fullPath = ((root as NSString).appendingPathComponent(relative) as NSString).standardizingPath
                guard fullPath.hasPrefix(fullRoot) else { continue }
                if FileManager.default.isExecutableFile(atPath: fullPath), ensureValidSignature(fullPath) { return fullPath }
            }
        }

        let userInstall = (Paths.home as NSString).appendingPathComponent(".opencode/bin/opencode")
        if FileManager.default.isExecutableFile(atPath: userInstall) { return userInstall }
        return Shell.which("opencode") ?? "opencode"
    }

    /// Bun haengt das Programm an das fertig gelinkte Binary an; die Linker-Signatur ist danach
    /// ungueltig, und neuere macOS-Versionen beenden so ein Binary sofort mit SIGKILL. OpenCode
    /// startete dann im Terminal und in tmux kommentarlos gar nicht. Ein ungueltig signierter
    /// Patch-Build wird deshalb ad hoc neu signiert; gelingt das nicht, faellt der Start auf die
    /// normale Installation zurueck, statt ein Binary zu starten, das nie laufen wird.
    private static func ensureValidSignature(_ path: String) -> Bool {
        let codesign = "/usr/bin/codesign"
        guard FileManager.default.isExecutableFile(atPath: codesign) else { return true }
        if Shell.run(codesign, ["--verify", path], timeout: 20).exitCode == 0 { return true }
        Logger.shared.warn("OpenLauncherService", "ensureValidSignature", "OpenCode-Patch-Build ungültig signiert, signiere neu",
                           ["path": path])
        let sign = Shell.run(codesign, ["--force", "--sign", "-", path], timeout: 60)
        let ok = sign.exitCode == 0 && Shell.run(codesign, ["--verify", path], timeout: 20).exitCode == 0
        if !ok {
            Logger.shared.error("OpenLauncherService", "ensureValidSignature",
                                "Neu-Signieren fehlgeschlagen, nutze die normale OpenCode-Installation",
                                ["path": path, "stderr": sign.stderr])
        }
        return ok
    }

    private static func normalizeThinkingLevel(_ thinkingLevel: String?) -> String? {
        guard let thinkingLevel, !thinkingLevel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return thinkingLevel.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    // ===================== opencode-Konfig =====================

    private static var modelStatePath: String {
        (Paths.home as NSString).appendingPathComponent(".local/state/opencode/model.json")
    }

    /// Merkt den Effort fuer OpenCode, ohne die Provider-Konfiguration anzufassen (Jarvis-Auftraege ueber OpenRouter).
    func setzeOpenCodeVariante(modelString: String, effort: String?) {
        Self.patchModelVariantState(modelString: modelString, thinkingLevel: effort)
    }

    private static func patchModelVariantState(modelString: String, thinkingLevel rawLevel: String?) {
        guard let thinkingLevel = normalizeThinkingLevel(rawLevel) else { return }

        let statePath = modelStatePath
        Paths.ensureDirectory((statePath as NSString).deletingLastPathComponent)

        var root = JSONNode.object()
        if Paths.fileExists(statePath) {
            let raw = Paths.readText(statePath)
            if !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                if let parsed = JSONNode.parse(raw) {
                    root = JSONNode.ensureObject(parsed)
                } else {
                    Logger.shared.warn("OpenLauncherService", "patchModelVariantState",
                                       "model.json konnte nicht gelesen werden, State wird neu aufgebaut",
                                       ["statePath": statePath])
                }
            }
        }

        let variants = root.getOrAddObject("variant")
        variants[modelString] = .string(thinkingLevel)
        Paths.writeAtomic(root.serialized(), to: statePath)
    }

    private static func readConfig() -> JSONNode {
        let configPath = resolveConfigPath()
        guard Paths.fileExists(configPath) else { return .object() }
        // BOM-frei sicherstellen (Kurzcheck opencode-cli §10.3): ein BOM bricht den Parse.
        var raw = Paths.readText(configPath)
        if raw.hasPrefix("\u{FEFF}") { raw.removeFirst() }
        if raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return .object() }
        return JSONNode.parse(raw) ?? .object()
    }

    private static func writeConfig(_ root: JSONNode) throws {
        let configPath = resolveConfigPath()
        Paths.ensureDirectory((configPath as NSString).deletingLastPathComponent)
        // Backup (.bak ueberschreibt den vorherigen Lauf - bewusst, nur ein Rollback-Punkt noetig).
        if Paths.fileExists(configPath) {
            let backup = configPath + ".bak"
            try? FileManager.default.removeItem(atPath: backup)
            try? FileManager.default.copyItem(atPath: configPath, toPath: backup)
        }
        // Temp-Datei + atomares Ersetzen (verhindert korrupte Config bei Absturz mitten im Schreiben).
        guard Paths.writeAtomic(root.serialized(), to: configPath) else {
            throw LauncherError.message("opencode-Konfig konnte nicht geschrieben werden: \(configPath)")
        }
    }

    private static func resolveConfigPath() -> String {
        let jsonc = (configDir as NSString).appendingPathComponent("opencode.jsonc")
        if Paths.fileExists(jsonc) { return jsonc }
        return (configDir as NSString).appendingPathComponent("opencode.json")
    }

    private static func patchProvider(_ root: JSONNode, slug: String, modelDisplayName: String,
                                      chosen: ProviderEntry, thinkingLevel: String?) -> JSONNode {
        // order enthaelt bewusst nur den gewaehlten Provider: exaktes Routing ohne Fallback.
        let order = JSONNode.array([.string(chosen.providerSlug)])

        let providerBlock = JSONNode.object()
        providerBlock["order"] = order
        providerBlock["allow_fallbacks"] = .bool(false)
        providerBlock["require_parameters"] = .bool(true)

        let optionsBlock = JSONNode.object()
        optionsBlock["provider"] = providerBlock
        clearThinkingOptions(optionsBlock)
        applyThinkingOptions(optionsBlock, providerId: "openrouter", slug: slug, thinkingLevel: thinkingLevel)

        // ensureObject-Ergebnis zurueckgeben, NICHT root: ist root ausnahmsweise kein Objekt
        // (korrupte opencode.json als Array/Skalar), liefert ensureObject ein neues, losgeloestes
        // Objekt - ein "return root" wuerde die Datei unveraendert zurueckschreiben und den Patch
        // still verwerfen. Fuer gueltige Objekt-Configs ist rootObject identisch mit root.
        let rootObject = JSONNode.ensureObject(root)
        let models = rootObject.getOrAddObject("provider").getOrAddObject("openrouter").getOrAddObject("models")
        let modelNode = models.getOrAddObject(slug)
        modelNode["name"] = .string("\(modelDisplayName) via \(chosen.providerName)")
        modelNode["options"] = optionsBlock

        return rootObject
    }

    /// Traegt den LM-Studio-Provider (OpenAI-kompatibel, lokal) samt gewaehltem Modell in die globale
    /// opencode-Konfig ein. Bestehende Eintraege bleiben erhalten, es wird nur ergaenzt.
    private static func patchLmStudioModel(_ root: JSONNode, slug: String, displayName: String) -> JSONNode {
        let rootObject = JSONNode.ensureObject(root)
        let provider = rootObject.getOrAddObject("provider").getOrAddObject(LmStudioService.providerId)
        provider["npm"] = .string("@ai-sdk/openai-compatible")
        provider["name"] = .string("LM Studio (lokal)")

        let options = provider.getOrAddObject("options")
        options["baseURL"] = .string(LmStudioService.baseUrl)
        // LM Studio prueft keinen Schluessel, das SDK verlangt aber einen nicht-leeren Wert.
        options["apiKey"] = .string("lm-studio")

        let modelNode = provider.getOrAddObject("models").getOrAddObject(slug)
        modelNode["name"] = .string(displayName)
        modelNode["tool_call"] = .bool(true)

        // Das Kontextfenster MUSS der Ladeeinstellung in LM Studio entsprechen. Steht hier eine
        // groessere Zahl, schickt OpenCode einen Prompt, den LM Studio ablehnt ("The number of tokens
        // to keep from the initial prompt is greater than the context length"); steht hier eine
        // kleinere, haelt OpenCode den Kontext fuer fast voll, startet sofort die Auto-Komprimierung
        // und komprimiert danach immer wieder das Komprimierte.
        //
        // Ist das Modell bereits geladen, gilt sein tatsaechlicher Wert - auch ein kleiner. Er wird
        // bewusst nicht auf ein Minimum angehoben: eine geschoente Zahl in der Konfig wuerde OpenCode
        // gegen ein Fenster rechnen lassen, das es gar nicht gibt. Ist das Modell noch nicht geladen,
        // gilt vorlaeufig der Wert, mit dem das Startskript laedt - es korrigiert den Eintrag danach
        // auf den echten Wert.
        // Ein vom Benutzer selbst geladenes Modell hat oft nur die LM-Studio-Vorgabe von 4096
        // Tokens. Dieser Wert darf NICHT in die Konfig wandern - OpenCode braucht allein fuer den
        // Systemprompt rund 7500 und braeche sofort ab. Das Startskript laedt in dem Fall sichtbar
        // mit groesserem Kontext neu und traegt den tatsaechlichen Wert danach nach. (Uebernommen
        // aus der Windows-Fassung, Commit 05a93eb84.)
        let loadedContext = LmStudioService.loadedContextLength(modelId: slug)
        let context = loadedContext >= LmStudioService.minimumAgentContext ? loadedContext : defaultLmStudioContext
        let limit = modelNode.getOrAddObject("limit")
        limit["context"] = .number(context)
        limit["output"] = .number(LmStudioService.outputLimit(for: context))
        return rootObject
    }

    private static func patchDirectModel(_ root: JSONNode, providerId: String, slug: String,
                                         displayName: String) -> JSONNode {
        // Siehe patchProvider: ensureObject-Ergebnis verwenden und zurueckgeben, damit der Patch auch
        // bei einer nicht-objektfoermigen Wurzel greift statt still verloren zu gehen.
        let rootObject = JSONNode.ensureObject(root)
        let providerNode = rootObject.getOrAddObject("provider").getOrAddObject(providerId)
        // Eine vorhandene Whitelist blendet alle nicht genannten Modelle aus; OpenCode meldet das gewaehlte
        // Modell dann als "not valid" und faellt auf ein anderes zurueck (GPT-6.1 Terra, Windows 1.24.106).
        if let whitelist = providerNode["whitelist"], case .array = whitelist.kind,
           !whitelist.items.contains(where: { $0.stringValue?.caseInsensitiveCompare(slug) == .orderedSame }) {
            whitelist.append(.string(slug))
        }
        let models = providerNode.getOrAddObject("models")
        let modelNode = models.getOrAddObject(slug)
        modelNode["name"] = .string(displayName)

        let optionsBlock = modelNode.getOrAddObject("options")
        // OpenCode-Varianten besitzen die aktive Reasoning-Stufe. Bliebe reasoningEffort in den
        // Modell-Optionen stehen, waere jede Anfrage darauf festgenagelt und ein Wechsel innerhalb
        // der Sitzung wirkungslos.
        clearThinkingOptions(optionsBlock)
        if usesPriorityServiceTier(providerId: providerId, slug: slug) { normalizeExistingOpenAIModels(models) }
        return rootObject
    }

    @discardableResult
    private static func removeLegacyGpt56Overrides(_ root: JSONNode) -> Bool {
        guard root.isObject,
              let providers = root["provider"], providers.isObject,
              let openAi = providers["openai"], openAi.isObject,
              let models = openAi["models"], models.isObject else { return false }

        var changed = false
        // GPT-6.3 Astra ersetzt 6.2 Astra (Frank, 11.12.2026).
        for slug in [gpt56SolSlug, gpt56SolFastSlug, gpt56TerraFastSlug,
                     gpt56LunaSlug, gpt56LunaFastSlug, "gpt-6.2-astra"] {
            if models.remove(slug) { changed = true }
        }
        return changed
    }

    private static func normalizeExistingOpenAIModels(_ models: JSONNode) {
        normalizeModelPair(models, normalSlug: gpt55Slug, fastSlug: gpt55FastSlug, displayName: "GPT-5.5")
    }

    private static func normalizeModelPair(_ models: JSONNode, normalSlug: String, fastSlug: String, displayName: String) {
        if let normal = models[normalSlug], normal.isObject {
            normal["name"] = .string(displayName)
            normal.remove("id")
            let normalOptions = normal.getOrAddObject("options")
            normalOptions.remove("serviceTier")
            clearThinkingOptions(normalOptions)
        }

        if let fast = models[fastSlug], fast.isObject {
            fast["id"] = .string(normalSlug)
            fast["name"] = .string("\(displayName) Fast")
            let fastOptions = fast.getOrAddObject("options")
            clearThinkingOptions(fastOptions)
            fastOptions["serviceTier"] = .string("priority")
        }
    }

    private static func usesPriorityServiceTier(providerId: String, slug: String) -> Bool {
        guard providerId.caseInsensitiveCompare("openai") == .orderedSame else { return false }
        var modelId = slug.trimmingCharacters(in: .whitespacesAndNewlines)
        if modelId.lowercased().hasPrefix("openai/") { modelId = String(modelId.dropFirst("openai/".count)) }
        return [gpt56SolFastSlug, gpt56TerraFastSlug, gpt56LunaFastSlug, gpt55FastSlug]
            .contains { $0.caseInsensitiveCompare(modelId) == .orderedSame }
    }

    private static func isGpt56Model(providerId: String, slug: String) -> Bool {
        guard providerId.caseInsensitiveCompare("openai") == .orderedSame else { return false }
        var modelId = slug.trimmingCharacters(in: .whitespacesAndNewlines)
        if modelId.lowercased().hasPrefix("openai/") { modelId = String(modelId.dropFirst("openai/".count)) }
        return [gpt56SolSlug, gpt56SolFastSlug, gpt56TerraSlug, gpt56TerraFastSlug,
                gpt56LunaSlug, gpt56LunaFastSlug]
            .contains { $0.caseInsensitiveCompare(modelId) == .orderedSame }
    }

    private static func applyThinkingOptions(_ optionsBlock: JSONNode, providerId: String,
                                             slug: String, thinkingLevel rawLevel: String?) {
        guard let thinkingLevel = normalizeThinkingLevel(rawLevel) else { return }

        let id = slug.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if providerId.caseInsensitiveCompare("openai") == .orderedSame
            || id.hasPrefix("openai/")
            || id.contains("gpt") {
            optionsBlock["reasoningEffort"] = .string(thinkingLevel)
            return
        }

        let reasoning = JSONNode.object()
        reasoning["effort"] = .string(thinkingLevel)
        optionsBlock["reasoning"] = reasoning
    }

    private static func clearThinkingOptions(_ optionsBlock: JSONNode) {
        optionsBlock.remove("reasoningEffort")
        optionsBlock.remove("reasoningSummary")
        optionsBlock.remove("reasoning")
        optionsBlock.remove("thinking")
        optionsBlock.remove("effort")
    }
}
