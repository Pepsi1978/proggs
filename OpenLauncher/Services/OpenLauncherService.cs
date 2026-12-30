using System.Diagnostics;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization.Metadata;
using OpenLauncher.Models;

namespace OpenLauncher.Services;

/// <summary>
/// Startet OpenCode mit einem gewählten Modell über einen gewählten Provider.
/// Vorgehen (Nutzer-Entscheidung: opencode.json schreiben + opencode starten):
///   1. Globale opencode.json (~/.config/opencode/opencode.json) BOM-frei einlesen
///      (Kurzcheck §10.3: UTF-8-BOM bricht Parse) und als JsonDocument verarbeiten.
///   2. provider.openrouter.models.<slug>.options.provider.order = [gewählter Provider]
///      + allow_fallbacks:false setzen. Dadurch läuft OpenCode exakt über den gewählten Provider.
///   3. Datei atomar + BOM-frei zurückschreiben (.bak Backup).
///   4. opencode -m openrouter/<slug> "<workdir>" in neuem Windows-Terminal starten.
/// OpenCode zeigt im Banner das Modell (openrouter/<slug>) und verbindet sich dann.
/// </summary>
public sealed class OpenLauncherService
{
    private const string Gpt55Slug = "gpt-5.5";
    private const string Gpt55FastSlug = "gpt-5.5-fast";
    private const string Gpt56SolSlug = "gpt-5.6-sol";
    private const string Gpt56SolFastSlug = "gpt-5.6-sol-fast";
    private const string Gpt56TerraSlug = "gpt-5.6-terra";
    private const string Gpt56TerraFastSlug = "gpt-5.6-terra-fast";
    private const string Gpt56LunaSlug = "gpt-5.6-luna";
    private const string Gpt56LunaFastSlug = "gpt-5.6-luna-fast";
    private const string ProgrammerProcessPriorityScript = """
function Set-ProgrammerProcessPriority {
    param([Diagnostics.Process]$Process, [string]$Label, [switch]$SkipAccessDenied)
    try {
        $Process.PriorityClass = [Diagnostics.ProcessPriorityClass]::AboveNormal
    } catch {
        # Elevated processes (e.g. an admin Windows Terminal) reject changes from a
        # non-elevated shell with ERROR_ACCESS_DENIED -- expected, not worth a warning.
        $baseError = $_.Exception.GetBaseException()
        if ($SkipAccessDenied -and $baseError -is [ComponentModel.Win32Exception] -and $baseError.NativeErrorCode -eq 5) {
            return
        }
        Write-Warning ($Label + ' konnte nicht auf AboveNormal gesetzt werden: ' + $_.Exception.Message)
    }
}
Set-ProgrammerProcessPriority ([Diagnostics.Process]::GetCurrentProcess()) 'PowerShell'
Get-Process -Name 'WindowsTerminal' -ErrorAction SilentlyContinue |
    ForEach-Object { Set-ProgrammerProcessPriority $_ 'Windows Terminal' -SkipAccessDenied }
""";

    /// <summary>
    /// Entfernt die Umgebung eines uebergeordneten KI-Agenten, bevor eine Sitzung startet.
    /// Der Launcher erbt die Umgebung des Prozesses, der ihn gestartet hat; wurde er aus einer
    /// Claude-Sitzung heraus gestartet (typisch: der Agent baut den Launcher und startet ihn neu),
    /// reicht er sie an jedes Terminal weiter, das er oeffnet. Folgen in der neuen Sitzung:
    ///   NO_COLOR=1                -> alle Farben aus (weisses statt oranges Logo, blasse Syntax,
    ///                                farblose Statusline-Trenner)
    ///   CLAUDE_CODE_CHILD_SESSION -> Sitzung startet als Kind-Sitzung: kein Transcript, dadurch
    ///                                kein ctx-Wert in der Statusline
    /// Der Effekt ueberlebt Neustarts, weil die betroffene Sitzung den Launcher erneut baut.
    /// CLAUDE_CONFIG_DIR bleibt bewusst stehen -- das Profil setzt es selbst.
    /// Das CLAUDE*-Muster faengt auch Marker ab, die kuenftige Claude-Versionen neu einfuehren.
    /// </summary>
    private const string InheritedAgentEnvScrubScript = """
foreach ($staleName in @('NO_COLOR', 'FORCE_COLOR', 'CLICOLOR', 'CLICOLOR_FORCE', 'AI_AGENT', 'GIT_TERMINAL_PROMPT')) {
    Remove-Item -LiteralPath "Env:$staleName" -ErrorAction SilentlyContinue
}
# Codex-Werkzeugprozesse verwenden TERM=dumb. In einer echten interaktiven Konsole
# verhindert dieser geerbte Wert die Farberkennung trotz entferntem NO_COLOR.
if ($env:TERM -eq 'dumb') {
    Remove-Item -LiteralPath 'Env:TERM' -ErrorAction SilentlyContinue
}
if ([string]::IsNullOrWhiteSpace($env:COLORTERM)) {
    Remove-Item -LiteralPath 'Env:COLORTERM' -ErrorAction SilentlyContinue
}
# Dazu die Marker einer Jarvis-Sitzung: Mit geerbter Auftragsnummer schwiegen die Profil-Hooks einer lokalen Sitzung,
# ein echter Auftrag setzt sie danach neu.
foreach ($staleAgent in @(Get-ChildItem Env: | Where-Object { ($_.Name -like 'CLAUDE*' -and $_.Name -ne 'CLAUDE_CONFIG_DIR') -or $_.Name -in 'JARVIS_AUFTRAG_ID', 'JARVIS_CLI', 'JARVIS_ELTERN_PID' })) {
    Remove-Item -LiteralPath "Env:$($staleAgent.Name)" -ErrorAction SilentlyContinue
}
""";

    /// <summary>
    /// Aktualisiert den geerbten Prozess-PATH vor jedem Sitzungsstart. Ein bereits laufender
    /// Launcher sieht spaetere Installationen oder PATH-Reparaturen sonst erst nach seinem Neustart.
    /// Prozesslokale Eintraege bleiben erhalten, waehrend der aktuelle Machine- und User-PATH
    /// Vorrang erhalten.
    /// </summary>
    private const string PersistentPathRefreshScript = """
$machinePath = [Environment]::GetEnvironmentVariable('Path', 'Machine')
$userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
$pathEntries = @($machinePath, $userPath, $env:Path) -split ';' |
    Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
    Select-Object -Unique
$env:Path = $pathEntries -join ';'
""";

    private static readonly TerminalTabColor[] TerminalTabColors =
    [
        new("black", "#0C0C0C"),
        new("red", "#C50F1F"),
        new("green", "#13A10E"),
        new("yellow", "#C19C00"),
        new("blue", "#0037DA"),
        new("purple", "#881798"),
        new("cyan", "#3A96DD"),
        new("white", "#CCCCCC"),
        new("bright-black", "#767676"),
        new("bright-red", "#E74856"),
        new("bright-green", "#16C60C"),
        new("bright-yellow", "#F9F1A5"),
        new("bright-blue", "#3B78FF"),
        new("bright-purple", "#B4009E"),
        new("bright-cyan", "#61D6D6"),
        new("bright-white", "#F2F2F2"),
    ];

    private static readonly TerminalTabColor[] ClaudeTerminalTabColors =
    [
        new("red", "#FF3B3B"),
        new("orange", "#FF8C42"),
        new("yellow", "#FFD93D"),
        new("green", "#4CAF50"),
        new("cyan", "#00BCD4"),
        new("blue", "#2196F3"),
        new("purple", "#9C27B0"),
        new("pink", "#FF1493"),
    ];

    /// <summary>Eigene Palette fuer Codex-CLI-Tabs -- kuehle Toene, damit sie sich auf einen Blick
    /// von den OpenCode- und den waermeren Claude-Tabs unterscheiden.</summary>
    private static readonly TerminalTabColor[] CodexTerminalTabColors =
    [
        new("teal", "#00897B"),
        new("mint", "#26C6A2"),
        new("sky", "#29B6F6"),
        new("indigo", "#5C6BC0"),
        new("violet", "#7E57C2"),
        new("slate", "#607D8B"),
        new("lime", "#9CCC65"),
        new("amber", "#FFB300"),
    ];

    private static readonly string ConfigDir = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
        ".config", "opencode");

    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        WriteIndented = true,
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
        TypeInfoResolver = new DefaultJsonTypeInfoResolver()
    };

    /// <summary>
    /// Schreibt bei OpenRouter die gewählte Provider-Order ohne Fallback. Native Direktmodelle
    /// werden über ihre unveränderte OpenCode-Modell-ID gestartet. Gibt den String für opencode -m zurück.
    /// </summary>
    public string ConfigureProvider(ModelEntry model, ProviderEntry chosen, IReadOnlyList<ProviderEntry> allProviders, string? thinkingLevel)
    {
        var log = Logger.Instance;
        var modelString = model.ModelString;
        thinkingLevel = NormalizeThinkingLevel(thinkingLevel);

        if (string.Equals(model.ProviderId, LmStudioService.ProviderId, StringComparison.OrdinalIgnoreCase))
        {
            // Lokales Modell: OpenCode kennt LM Studio nicht von Haus aus. Der Provider-Block
            // (OpenAI-kompatibler Endpunkt auf localhost:1234) wird deshalb hier in die globale
            // Konfig geschrieben, und der LM-Studio-Server wird gestartet. Das Modell selbst
            // laedt LM Studio per JIT-Loading bei der ersten Anfrage.
            var root = ReadConfig();
            root = PatchLmStudioModel(root, model.Slug, model.DisplayName);
            WriteConfig(root);
            var serverOk = LmStudioService.EnsureServerRunning();
            // Das Modell selbst wird NICHT hier geladen: ein 26B-Modell braucht dafuer Minuten und
            // wuerde die Oberflaeche einfrieren, bevor das Terminal ueberhaupt aufgeht. Das
            // Laden mit ausreichend Kontext passiert sichtbar im Startskript des Terminals.
            log.Info("OpenLauncherService", "ConfigureProvider", "LM-Studio-Modell gesetzt",
                new { model = modelString, serverOk });
            return modelString;
        }

        if (!string.Equals(model.ProviderId, "openrouter", StringComparison.OrdinalIgnoreCase))
        {
            var usesPriorityServiceTier = UsesPriorityServiceTier(model.ProviderId, model.Slug);
            if (IsGpt56Model(model.ProviderId, model.Slug))
            {
                // GPT-5.6 einschließlich der drei Fast-Varianten ist im OpenCode-Katalog nativ
                // definiert. Eigene model.id/options-Overrides können von dieser Definition
                // abweichen; deshalb nur die exakte native Modell-ID an -m weiterreichen.
                var root = ReadConfig();
                if (RemoveLegacyGpt56Overrides(root)) WriteConfig(root);
                if (!string.IsNullOrWhiteSpace(thinkingLevel)) PatchModelVariantState(modelString, thinkingLevel);
                log.Info("OpenLauncherService", "ConfigureProvider", "Natives OpenCode-GPT-5.6-Modell gesetzt", new
                {
                    model = modelString,
                    thinkingLevel,
                    serviceTier = usesPriorityServiceTier ? "priority" : "standard"
                });
                return modelString;
            }

            // Selbst hinzugefuegte Modelle stehen nicht im OpenCode-Katalog (models.dev). Ohne
            // eigenen provider.<id>.models.<slug>-Eintrag kennt OpenCode die Modell-ID nicht und
            // bricht mit "invalid model" ab. Deshalb wird jedes benutzerdefinierte Direktmodell
            // immer in die Konfig geschrieben -- auch dann, wenn es keine Denkstufe gibt.
            // Google-Modelle (Gemini 4 Neon, Hydrogen ...) stehen ebenfalls nicht sicher im OpenCode-Katalog: immer eintragen.
            if (model.IsUserDefined || !string.IsNullOrWhiteSpace(thinkingLevel) || usesPriorityServiceTier
                || string.Equals(model.ProviderId, ModelRegistry.GoogleProviderId, StringComparison.OrdinalIgnoreCase))
            {
                var root = ReadConfig();
                root = PatchDirectModel(root, model.ProviderId, model.Slug, model.DisplayName, thinkingLevel);
                // Abgeloeste Modelle (GPT-6.2 Astra -> 6.3 Astra) auch aus der OpenCode-eigenen Modellwahl nehmen.
                RemoveLegacyGpt56Overrides(root);
                WriteConfig(root);
                if (!string.IsNullOrWhiteSpace(thinkingLevel)) PatchModelVariantState(modelString, thinkingLevel);
                log.Info("OpenLauncherService", "ConfigureProvider", "Direktmodell-Variante gesetzt", new
                {
                    model = modelString,
                    thinkingLevel,
                    serviceTier = usesPriorityServiceTier ? "priority" : null
                });
            }
            log.Info("OpenLauncherService", "ConfigureProvider", $"Direktmodell ohne OpenRouter-Routing: {modelString}");
            return modelString;
        }

        try
        {
            var root = ReadConfig();
            root = PatchProvider(root, model.Slug, model.DisplayName, chosen, allProviders, thinkingLevel);
            WriteConfig(root);
            PatchModelVariantState(modelString, thinkingLevel);
            log.Info("OpenLauncherService", "ConfigureProvider",
                $"opencode-Konfig gepatched: {model.Slug} via {chosen.ProviderName}",
                new { order = new[] { chosen.ProviderSlug }, thinkingLevel });
        }
        catch (Exception ex)
        {
            log.Error("OpenLauncherService", "ConfigureProvider", ex, new { model.Slug, model.ProviderId, chosen.ProviderName });
            throw;
        }

        return modelString;
    }

    /// <summary>Startet opencode in einem neuen Windows-Terminal-Fenster.</summary>
    /// <param name="initialPromptFile">Optional: Datei, deren Inhalt als erste Nachricht an OpenCode geht (Jarvis-Aufträge, --prompt).</param>
    /// <param name="jarvisAuftragId">Optional: Nummer des Jarvis-Auftrags (JARVIS_AUFTRAG_ID); damit wird das Plugin jarvis-auftrag.js aktiv.</param>
    /// <param name="title">Optional: Titel des Terminal-Tabs (sonst OpenCode-Farbe-Effort).</param>
    public void Launch(string modelString, string workDir, string? thinkingLevel, string profileConfigPath, string workMode, bool useTmux = false,
        string? initialPromptFile = null, string? jarvisAuftragId = null, string? title = null)
    {
        var log = Logger.Instance;
        FrischeUmgebung.Auffrischen();
        thinkingLevel = NormalizeThinkingLevel(thinkingLevel);
        try
        {
            Directory.CreateDirectory(workDir);

            // Bevorzugt Windows Terminal (AppX, evtl. nicht im PATH) — Fallback: eigene Konsole.
            var wt = ResolveWt();
            var tabColor = PickTerminalTabColor();
            // WICHTIG: opencode wird über ein Temp-Script (-File) gestartet, NICHT über einen
            // inline "-Command"-String. Ein solcher String enthielte das Semikolon aus
            // "$env:OPENCODE_CONFIG='...'; & opencode ...". Windows Terminal deutet ';' in seiner
            // Argumentliste als eigenen Kommando-Trenner und versucht den Teil dahinter als
            // separates Programm zu starten (Fehler 0x80070002 "Die angegebene Datei wurde nicht
            // gefunden") — es öffnen sich ein leeres pwsh-Fenster (Teil vor ';') und ein
            // Fehler-Fenster (Teil danach), bis der Konsolen-Fallback ohne wt greift. Ein
            // -File-Script hat kein ';' in der wt-Argumentliste und ist immun (gleiche Technik
            // wie der bereits funktionierende Claude-Code-Weg).
            var innerScript = BuildOpenCodeStartScript(modelString, workDir, thinkingLevel, profileConfigPath, workMode, initialPromptFile, jarvisAuftragId);
            var shell = ResolvePowerShellExecutable();
            if (useTmux) innerScript = TmuxLauncher.BuildStartScript(innerScript, workDir, shell.Path);
            var robustLauncherScript = shell.IsPwsh ? ResolveRobustLauncherScript() : null;

            if (!string.IsNullOrEmpty(wt) && !string.IsNullOrEmpty(robustLauncherScript))
            {
                var robustProcess = LaunchOpenCodeViaRobustPowerShell(wt, robustLauncherScript, shell.Path, innerScript, workDir, modelString, thinkingLevel, tabColor, log, title);
                log.Info("OpenLauncherService", "Launch", $"robuster Windows-Terminal-Launcher gestartet (PID {robustProcess?.Id})", new { modelString, workDir, thinkingLevel, tabColor = tabColor.Name });
                return;
            }

            var psi = new ProcessStartInfo
            {
                UseShellExecute = false,
                CreateNoWindow = false,
                WorkingDirectory = workDir,
            };

            if (!string.IsNullOrEmpty(wt))
            {
                log.Warn("OpenLauncherService", "Launch", shell.IsPwsh
                    ? "start-wt-common.ps1 nicht gefunden; nutze direkten Windows-Terminal-Start ohne Retry-Wrapper"
                    : "pwsh.exe nicht gefunden; nutze Windows PowerShell ohne Retry-Wrapper");
                psi.FileName = wt;
                psi.ArgumentList.Add("new-tab");
                psi.ArgumentList.Add("--tabColor");
                psi.ArgumentList.Add(tabColor.Hex);
                psi.ArgumentList.Add("--title");
                psi.ArgumentList.Add(title ?? (string.IsNullOrWhiteSpace(thinkingLevel) ? $"OpenCode-{tabColor.Name}" : $"OpenCode-{tabColor.Name}-{thinkingLevel}"));
                psi.ArgumentList.Add("--startingDirectory");
                psi.ArgumentList.Add(workDir);
                psi.ArgumentList.Add(shell.Path);
                psi.ArgumentList.Add("-NoExit");
                psi.ArgumentList.Add("-ExecutionPolicy");
                psi.ArgumentList.Add("Bypass");
                psi.ArgumentList.Add("-File");
                psi.ArgumentList.Add(innerScript);
                log.Info("OpenLauncherService", "Launch", $"Terminal-Tabfarbe gewählt: {tabColor.Name} ({tabColor.Hex})");
            }
            else
            {
                psi.FileName = shell.Path;
                psi.ArgumentList.Add("-NoExit");
                psi.ArgumentList.Add("-ExecutionPolicy");
                psi.ArgumentList.Add("Bypass");
                psi.ArgumentList.Add("-File");
                psi.ArgumentList.Add(innerScript);
            }

            var p = Process.Start(psi);
            log.Info("OpenLauncherService", "Launch", $"opencode gestartet (PID {p?.Id})", new { modelString, workDir, thinkingLevel, wtUsed = wt != null });
        }
        catch (Exception ex)
        {
            log.Error("OpenLauncherService", "Launch", ex, new { modelString, workDir, thinkingLevel });
            throw;
        }
    }

    /// <summary>Startet Claude Code wie die Desktop-Verknüpfung, aber mit gewähltem Modell und Effort.</summary>
    /// <param name="claudeConfigDir">
    /// Config-Ordner des gewaehlten Profils (Profiles/ClaudeCode/&lt;id&gt;) -> CLAUDE_CONFIG_DIR.
    /// Standard/Strikt tragen versionierte skills/rules/agents/commands, Minimal ist regelfrei
    /// (Skills per Junction). Praktisch immer gesetzt; bei null (nicht mehr vorgesehen) wuerde Claude
    /// auf das echte ~/.claude zurueckfallen.
    /// </param>
    /// <param name="remoteControlName">Optional: Sitzung mit Remote Control unter diesem Namen (Jarvis-Aufträge).</param>
    /// <param name="initialPromptFile">Optional: Datei, deren Inhalt als erste Nachricht an Claude geht (ersetzt /color).</param>
    public void LaunchClaudeCode(string modelId, string workDir, string? effortLevel, string? claudeConfigDir = null, bool useTmux = false,
        string? remoteControlName = null, string? initialPromptFile = null, string? jarvisAuftragId = null)
    {
        var log = Logger.Instance;
        FrischeUmgebung.Auffrischen();
        effortLevel = NormalizeThinkingLevel(effortLevel);
        try
        {
            Directory.CreateDirectory(workDir);
            var wt = ResolveWt();
            var tabColor = PickClaudeTerminalTabColor();
            var innerScript = BuildClaudeCodeStartScript(modelId, workDir, effortLevel, tabColor.Name, claudeConfigDir, embeddedTerminal: useTmux,
                remoteControlName: remoteControlName, initialPromptFile: initialPromptFile, jarvisAuftragId: jarvisAuftragId);
            var shell = ResolvePowerShellExecutable();
            if (useTmux) innerScript = TmuxLauncher.BuildStartScript(innerScript, workDir, shell.Path);
            var robustLauncherScript = shell.IsPwsh ? ResolveRobustLauncherScript() : null;

            if (!string.IsNullOrEmpty(wt) && !string.IsNullOrEmpty(robustLauncherScript))
            {
                var process = LaunchClaudeCodeViaRobustPowerShell(wt, robustLauncherScript, shell.Path, innerScript, workDir, modelId, effortLevel, tabColor, log);
                log.Info("OpenLauncherService", "LaunchClaudeCode", $"robuster Claude-Code-Launcher gestartet (PID {process?.Id})", new { modelId, workDir, effortLevel, tabColor = tabColor.Name });
                return;
            }

            var psi = new ProcessStartInfo
            {
                UseShellExecute = false,
                CreateNoWindow = false,
                WorkingDirectory = workDir,
            };
            if (!string.IsNullOrEmpty(wt))
            {
                psi.FileName = wt;
                psi.ArgumentList.Add("new-tab");
                psi.ArgumentList.Add("--tabColor");
                psi.ArgumentList.Add(tabColor.Hex);
                psi.ArgumentList.Add("--title");
                psi.ArgumentList.Add(BuildClaudeCodeTitle(tabColor.Name, effortLevel));
                psi.ArgumentList.Add("--startingDirectory");
                psi.ArgumentList.Add(workDir);
                psi.ArgumentList.Add(shell.Path);
                psi.ArgumentList.Add("-NoExit");
                psi.ArgumentList.Add("-ExecutionPolicy");
                psi.ArgumentList.Add("Bypass");
                psi.ArgumentList.Add("-File");
                psi.ArgumentList.Add(innerScript);
            }
            else
            {
                psi.FileName = shell.Path;
                psi.ArgumentList.Add("-NoExit");
                psi.ArgumentList.Add("-ExecutionPolicy");
                psi.ArgumentList.Add("Bypass");
                psi.ArgumentList.Add("-File");
                psi.ArgumentList.Add(innerScript);
            }

            var p = Process.Start(psi);
            log.Info("OpenLauncherService", "LaunchClaudeCode", $"Claude Code gestartet (PID {p?.Id})", new { modelId, workDir, effortLevel, wtUsed = wt != null });
        }
        catch (Exception ex)
        {
            log.Error("OpenLauncherService", "LaunchClaudeCode", ex, new { modelId, workDir, effortLevel });
            throw;
        }
    }

    /// <summary>
    /// Startet das eigenstaendige Codex CLI (OpenAI) statt OpenCode in einem neuen
    /// Windows-Terminal-Fenster. Die Profilregeln stehen bereits in der AGENTS.md des
    /// Arbeitsverzeichnisses (InstructionProfileService.ActivateCodexProjectAgents) -- Codex liest
    /// sie von dort als Projekt-Dokument ein. <paramref name="codexHome"/> ist das eigene
    /// Codex-Zuhause des Launchers (InstructionProfileService.PrepareCodexHome): es haelt die
    /// persoenliche ~/.codex-Umgebung -- globale AGENTS.md, Plugins, MCP-Server, Hooks,
    /// angepasste Statuszeile -- vollstaendig aus der Sitzung heraus.
    /// </summary>
    /// <param name="initialPromptFile">Optional: Datei, deren Inhalt als erste Nachricht an Codex geht (Jarvis-Aufträge).</param>
    /// <param name="jarvisAuftragId">Optional: Nummer des Jarvis-Auftrags (JARVIS_AUFTRAG_ID); die Sitzung meldet damit über jarvis_hook.py melde.</param>
    public void LaunchCodexCli(ModelEntry model, string workDir, string? effortLevel, string codexHome, bool useTmux = false,
        string? initialPromptFile = null, string? jarvisAuftragId = null, string? title = null)
    {
        var log = Logger.Instance;
        FrischeUmgebung.Auffrischen();
        var slug = ResolveCodexModelSlug(model.Slug, out var serviceTier);
        var effort = NormalizeCodexEffort(effortLevel);

        try
        {
            Directory.CreateDirectory(workDir);
            var wt = ResolveWt();
            var tabColor = PickCodexTerminalTabColor();
            var innerScript = BuildCodexStartScript(slug, workDir, effort, serviceTier, codexHome, initialPromptFile, jarvisAuftragId);
            var shell = ResolvePowerShellExecutable();
            if (useTmux) innerScript = TmuxLauncher.BuildStartScript(innerScript, workDir, shell.Path);
            var robustLauncherScript = shell.IsPwsh ? ResolveRobustLauncherScript() : null;
            title ??= BuildCodexTitle(tabColor.Name, effort);

            if (!string.IsNullOrEmpty(wt) && !string.IsNullOrEmpty(robustLauncherScript))
            {
                var process = LaunchCodexCliViaRobustPowerShell(wt, robustLauncherScript, shell.Path, innerScript, workDir, title, slug, effort, tabColor, log);
                log.Info("OpenLauncherService", "LaunchCodexCli", $"robuster Codex-CLI-Launcher gestartet (PID {process?.Id})", new { slug, workDir, effort, serviceTier, tabColor = tabColor.Name });
                return;
            }

            var psi = new ProcessStartInfo
            {
                UseShellExecute = false,
                CreateNoWindow = false,
                WorkingDirectory = workDir,
            };
            if (!string.IsNullOrEmpty(wt))
            {
                psi.FileName = wt;
                psi.ArgumentList.Add("new-tab");
                psi.ArgumentList.Add("--tabColor");
                psi.ArgumentList.Add(tabColor.Hex);
                psi.ArgumentList.Add("--title");
                psi.ArgumentList.Add(title);
                psi.ArgumentList.Add("--startingDirectory");
                psi.ArgumentList.Add(workDir);
                psi.ArgumentList.Add(shell.Path);
            }
            else
            {
                psi.FileName = shell.Path;
            }
            psi.ArgumentList.Add("-NoExit");
            psi.ArgumentList.Add("-ExecutionPolicy");
            psi.ArgumentList.Add("Bypass");
            psi.ArgumentList.Add("-File");
            psi.ArgumentList.Add(innerScript);

            var p = Process.Start(psi);
            log.Info("OpenLauncherService", "LaunchCodexCli", $"Codex CLI gestartet (PID {p?.Id})", new { slug, workDir, effort, serviceTier, wtUsed = wt != null });
        }
        catch (Exception ex)
        {
            log.Error("OpenLauncherService", "LaunchCodexCli", ex, new { model.Slug, workDir, effortLevel });
            throw;
        }
    }

    /// <summary>
    /// Startet das originale Kimi Code CLI (Moonshot AI, ~/.kimi-code/bin/kimi) mit dem gewaehlten
    /// Kimi-Code-Modell. Das Profil steht wie bei Codex in der AGENTS.md des Arbeitsverzeichnisses.
    /// Angemeldet ist das CLI selbst (kimi login ueber kimi.ai). Die Effort-Stufe kennt das CLI
    /// nicht als Schalter: sie wird in ~/.kimi-code/config.toml gesetzt ([thinking] effort und
    /// default_effort des Modells), der Rest der Datei bleibt unveraendert.
    /// </summary>
    public void LaunchKimiCli(ModelEntry model, string workDir, string? effortLevel, bool useTmux = false,
        string? initialPromptFile = null, string? jarvisAuftragId = null, string? customTitle = null)
    {
        var log = Logger.Instance;
        FrischeUmgebung.Auffrischen();
        var effort = NormalizeThinkingLevel(effortLevel);
        if (effort is not ("low" or "high" or "max")) effort = null;
        var alias = $"kimi-code/{model.Slug}";

        try
        {
            if (effort != null) SetKimiEffort(alias, effort);
            Directory.CreateDirectory(workDir);
            var wt = ResolveWt();
            var tabColor = PickCodexTerminalTabColor();
            var innerScript = BuildKimiStartScript(alias, workDir, log.LogPath, initialPromptFile, jarvisAuftragId);
            var shell = ResolvePowerShellExecutable();
            if (useTmux) innerScript = TmuxLauncher.BuildStartScript(innerScript, workDir, shell.Path);
            var title = customTitle ?? (string.IsNullOrWhiteSpace(effort) ? $"Kimi-{tabColor.Name}" : $"Kimi-{tabColor.Name}-{effort}");
            var robustLauncherScript = shell.IsPwsh ? ResolveRobustLauncherScript() : null;

            // Wie Claude und Codex: Reiter im offenen Terminal-Fenster (-w 0), farbiger Reiter und
            // Pruefung, dass die innere Sitzung wirklich laeuft.
            if (!string.IsNullOrEmpty(wt) && !string.IsNullOrEmpty(robustLauncherScript))
            {
                var process = LaunchCodexCliViaRobustPowerShell(wt, robustLauncherScript, shell.Path, innerScript, workDir, title, alias, effort, tabColor, log, "openlauncher-kimi-cli-");
                log.Info("OpenLauncherService", "LaunchKimiCli", $"robuster Kimi-CLI-Launcher gestartet (PID {process?.Id})", new { alias, workDir, effort, tabColor = tabColor.Name });
                return;
            }

            var psi = new ProcessStartInfo
            {
                UseShellExecute = false,
                CreateNoWindow = false,
                WorkingDirectory = workDir,
            };
            if (!string.IsNullOrEmpty(wt))
            {
                psi.FileName = wt;
                psi.ArgumentList.Add("new-tab");
                psi.ArgumentList.Add("--tabColor");
                psi.ArgumentList.Add(tabColor.Hex);
                psi.ArgumentList.Add("--title");
                psi.ArgumentList.Add(title);
                psi.ArgumentList.Add("--startingDirectory");
                psi.ArgumentList.Add(workDir);
                psi.ArgumentList.Add(shell.Path);
            }
            else
            {
                psi.FileName = shell.Path;
            }
            psi.ArgumentList.Add("-NoExit");
            psi.ArgumentList.Add("-ExecutionPolicy");
            psi.ArgumentList.Add("Bypass");
            psi.ArgumentList.Add("-File");
            psi.ArgumentList.Add(innerScript);

            var p = Process.Start(psi);
            log.Info("OpenLauncherService", "LaunchKimiCli", $"Kimi Code CLI gestartet (PID {p?.Id})", new { alias, workDir, effort, wtUsed = wt != null });
        }
        catch (Exception ex)
        {
            log.Error("OpenLauncherService", "LaunchKimiCli", ex, new { model.Slug, workDir, effortLevel });
            throw;
        }
    }

    /// <summary>
    /// Setzt in ~/.kimi-code/config.toml nur die Zeilen "effort" unter [thinking] und
    /// "default_effort" unter [models."&lt;alias&gt;"]. Alles andere (auch die Anmeldedaten-Verweise)
    /// bleibt Byte fuer Byte stehen; der Dateiinhalt wird nie protokolliert.
    /// </summary>
    private static void SetKimiEffort(string alias, string effort)
    {
        var path = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".kimi-code", "config.toml");
        if (!File.Exists(path)) return;
        var lines = File.ReadAllLines(path).ToList();
        var section = string.Empty;
        var changed = false;
        for (var i = 0; i < lines.Count; i++)
        {
            var trimmed = lines[i].Trim();
            if (trimmed.StartsWith('[')) { section = trimmed; continue; }
            var key = trimmed.Split('=', 2)[0].Trim();
            if ((section == "[thinking]" && key == "effort") ||
                (section == $"[models.\"{alias}\"]" && key == "default_effort"))
            {
                var updated = $"{key} = \"{effort}\"";
                if (lines[i] != updated) { lines[i] = updated; changed = true; }
            }
        }
        if (changed) File.WriteAllLines(path, lines, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
    }

    /// <summary>
    /// Temp-Script fuer den Kimi-Start (-File statt inline -Command, wie beim Codex-Weg).
    /// --auto (Never Ask): Kimi fragt nie nach, alle Aktionen und Entscheidungen laufen automatisch.
    /// </summary>
    private static string BuildKimiStartScript(string alias, string workDir, string logPath, string? initialPromptFile = null, string? jarvisAuftragId = null)
    {
        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-kimi-cli-{Guid.NewGuid():N}.ps1");
        var script = $$"""
$ErrorActionPreference = 'Continue'
{{ProgrammerProcessPriorityScript}}
[Console]::Write("`e[?1004l")
Set-Location -LiteralPath {{PowerShellLiteral(workDir)}}

# Aktuellen persistenten Windows-PATH laden, damit kimi.exe (~/.kimi-code/bin) erreichbar ist.
{{PersistentPathRefreshScript}}

# Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
{{InheritedAgentEnvScrubScript}}

$profilePath = Join-Path $HOME 'Documents\PowerShell\Microsoft.PowerShell_profile.ps1'
if (Test-Path $profilePath) {
    . $profilePath
}

try {
    $agentsFile = Join-Path {{PowerShellLiteral(workDir)}} 'AGENTS.md'
    if (Test-Path -LiteralPath $agentsFile) {
        $firstLine = (Get-Content -LiteralPath $agentsFile -TotalCount 1 -ErrorAction SilentlyContinue)
        Write-Host ("[OpenLauncher] Profil-AGENTS.md aktiv: {0}" -f $firstLine) -ForegroundColor DarkGray
    } else {
        Write-Host "[OpenLauncher] Achtung: keine AGENTS.md im Arbeitsverzeichnis - Kimi startet ohne Profil." -ForegroundColor Yellow
    }
    $kimi = Get-Command kimi -ErrorAction SilentlyContinue
    $kimiPath = if ($kimi) { $kimi.Source } else { Join-Path $HOME '.kimi-code\bin\kimi.exe' }
    # Jarvis-Auftrag: Die Sitzung meldet ihre Schritte mit dieser Nummer. Kimi kennt keine erste Nachricht fuer die TUI, nur -p
    # (ein Durchlauf ohne Rueckfragen). Danach geht dieselbe Sitzung interaktiv weiter (-c), damit Frank am PC nachschauen kann.
    $jarvisAuftragId = {{PowerShellLiteral(jarvisAuftragId ?? string.Empty)}}
    if ($jarvisAuftragId) { $env:JARVIS_AUFTRAG_ID = $jarvisAuftragId }
    $initialPromptFile = {{PowerShellLiteral(initialPromptFile ?? string.Empty)}}
    $kimiResume = @()
    if ($initialPromptFile -and (Test-Path -LiteralPath $initialPromptFile)) {
        $jarvisPrompt = Get-Content -Raw -Encoding utf8 -LiteralPath $initialPromptFile
        # Windows erlaubt rund 32.000 Zeichen je Befehlszeile; Auftraege duerfen laenger sein.
        if ($jarvisPrompt.Length -gt 28000) { $jarvisPrompt = "Dein vollstaendiger Auftrag steht in der Datei $initialPromptFile. Lies sie zuerst ganz und fuehre ihn genau so aus." }
        # Beendet sich Kimi direkt nach dem Oeffnen sofort (siehe unten), lief der Auftrag nicht: neu versuchen und nie still weitermachen.
        $promptVersuch = 0
        do {
            $promptVersuch++
            $promptStart = Get-Date
            # Ohne --auto: -p laeuft ohnehin ohne Rueckfragen, und Kimi 2.4 bricht bei beiden zusammen sofort ab.
            # Mitlesen fuer die Sitzungskennung am Ende der Ausgabe.
            & $kimiPath -m {{PowerShellLiteral(alias)}} -p $jarvisPrompt 2>&1 | Tee-Object -Variable promptAusgabe
            $promptExit = $LASTEXITCODE
            # Ein schneller Lauf mit Exit 0 ist ein erledigter kurzer Auftrag: Eine Wiederholung fuehrte ihn doppelt aus. Neu versucht wird nur ein Sofort-Abbruch.
            $promptSofortAbbruch = $promptExit -ne 0 -and ((Get-Date) - $promptStart).TotalSeconds -lt 5
            if ($promptSofortAbbruch -and $promptVersuch -lt 3) { Start-Sleep -Milliseconds 1000 }
        } while ($promptSofortAbbruch -and $promptVersuch -lt 3)
        if ($promptExit -eq 0) {
            # Genau diese Sitzung fortsetzen: -c naehme die neueste im Ordner, also womoeglich die eines parallelen Auftrags. Nur wenn Kimi keine nennt, bleibt -c.
            $promptSitzung = [regex]::Matches(($promptAusgabe | Out-String), 'kimi -r (\S+)') | Select-Object -Last 1
            $kimiResume = if ($promptSitzung) { @('-S', $promptSitzung.Groups[1].Value) } else { @('-c') }
        } elseif ($jarvisAuftragId) {
            python (Join-Path $HOME 'proggs\Jarvis\werkzeuge\pc-bruecke\jarvis_hook.py') melde fehler "Kimi konnte den Auftrag nicht ausfuehren (Exit-Code $promptExit), er ist nicht erledigt. Bitte am PC nachsehen, vielleicht fehlt die Anmeldung."
        }
    }
    # --auto (Never Ask) immer. Direkt nach dem Oeffnen eines Terminals beendet sich Kimi gelegentlich sofort
    # (Terminal noch nicht bereit) -- dann bis zu zwei weitere Versuche statt eines leeren Prompts.
    $attempt = 0
    do {
        $attempt++
        $startedAt = Get-Date
        & $kimiPath --auto -m {{PowerShellLiteral(alias)}} @kimiResume
        $kimiExit = $LASTEXITCODE
        $kimiSeconds = [Math]::Round(((Get-Date) - $startedAt).TotalSeconds, 1)
        $quickExit = $kimiSeconds -lt 5
        # Jedes Kimi-Ende ins Launcher-Log, damit ein Sofort-Beenden spaeter zuzuordnen ist.
        try {
            $logEntry = [ordered]@{
                ts = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ss.fff')
                level = if ($quickExit -or $kimiExit -ne 0) { 'WARN' } else { 'INFO' }
                module = 'KimiStartScript'
                fn = 'KimiExit'
                msg = if ($quickExit) { 'Kimi Code CLI hat sich sofort beendet' } else { 'Kimi Code CLI beendet' }
                ctx = [ordered]@{ alias = {{PowerShellLiteral(alias)}}; attempt = $attempt; exitCode = $kimiExit; seconds = $kimiSeconds }
            }
            Add-Content -LiteralPath {{PowerShellLiteral(logPath)}} -Value ($logEntry | ConvertTo-Json -Compress -Depth 4) -Encoding utf8
        } catch {
            Write-Host ("[OpenLauncher] Kimi-Ende konnte nicht ins Launcher-Log geschrieben werden: {0}" -f $_.Exception.Message) -ForegroundColor DarkGray
        }
        if ($quickExit -and $attempt -lt 3) {
            Write-Host ("[OpenLauncher] Kimi hat sich sofort beendet (Exit {0}) - neuer Versuch {1}/3 ..." -f $kimiExit, ($attempt + 1)) -ForegroundColor Yellow
            Start-Sleep -Milliseconds 1000
        }
    } while ($quickExit -and $attempt -lt 3)
    if ($kimiExit -ne 0) {
        Write-Host ("[OpenLauncher] Kimi beendet mit Exit-Code {0}." -f $kimiExit) -ForegroundColor Yellow
    }
} finally {
    [Console]::Write("`e[?1004l")
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        return tempScript;
    }

    /// <summary>
    /// Startet die Antigravity CLI (Google, agy) mit dem gewaehlten Gemini-Modell. Nur sie bedient seit
    /// 18.06.2026 das private Google-AI-Abo (Pro/Ultra) per Google-Anmeldung; die Gemini CLI lehnt
    /// "Login with Google" fuer Privatkonten ab. Angemeldet ist agy selbst (Browser-OAuth beim ersten
    /// Start, Token im Windows-Anmeldeinformationsspeicher). agy liest die AGENTS.md des
    /// Arbeitsverzeichnisses, dort stehen Profil und Modus wie bei Codex/Kimi. Modell und Denkstufe
    /// gehen als Schalter mit (--model, --effort), ~/.gemini bleibt unberuehrt.
    /// </summary>
    public void LaunchAntigravityCli(ModelEntry model, string workDir, string? effortLevel, bool useTmux = false,
        string? initialPromptFile = null, string? jarvisAuftragId = null, string? customTitle = null)
    {
        var log = Logger.Instance;
        FrischeUmgebung.Auffrischen();
        var effort = NormalizeThinkingLevel(effortLevel);
        if (effort is not ("low" or "medium" or "high" or "xhigh" or "max")) effort = null;
        var slug = model.Slug.Trim();

        try
        {
            Directory.CreateDirectory(workDir);
            var wt = ResolveWt();
            var tabColor = PickCodexTerminalTabColor();
            var innerScript = BuildAntigravityStartScript(slug, effort, workDir, log.LogPath, initialPromptFile, jarvisAuftragId);
            var shell = ResolvePowerShellExecutable();
            if (useTmux) innerScript = TmuxLauncher.BuildStartScript(innerScript, workDir, shell.Path);
            var title = customTitle ?? (string.IsNullOrWhiteSpace(effort) ? $"Agy-{tabColor.Name}" : $"Agy-{tabColor.Name}-{effort}");
            var robustLauncherScript = shell.IsPwsh ? ResolveRobustLauncherScript() : null;

            // Wie Claude, Codex und Kimi: Reiter im offenen Terminal-Fenster (-w 0), farbiger Reiter
            // und Pruefung, dass die innere Sitzung wirklich laeuft. agy nie ohne eigene Konsole
            // starten (Fokusklau, antigravity-cli #938).
            if (!string.IsNullOrEmpty(wt) && !string.IsNullOrEmpty(robustLauncherScript))
            {
                var process = LaunchCodexCliViaRobustPowerShell(wt, robustLauncherScript, shell.Path, innerScript, workDir, title, slug, effort, tabColor, log, "openlauncher-agy-cli-");
                log.Info("OpenLauncherService", "LaunchAntigravityCli", $"robuster Antigravity-CLI-Launcher gestartet (PID {process?.Id})", new { slug, workDir, effort, tabColor = tabColor.Name });
                return;
            }

            var psi = new ProcessStartInfo
            {
                UseShellExecute = false,
                CreateNoWindow = false,
                WorkingDirectory = workDir,
            };
            if (!string.IsNullOrEmpty(wt))
            {
                psi.FileName = wt;
                psi.ArgumentList.Add("new-tab");
                psi.ArgumentList.Add("--tabColor");
                psi.ArgumentList.Add(tabColor.Hex);
                psi.ArgumentList.Add("--title");
                psi.ArgumentList.Add(title);
                psi.ArgumentList.Add("--startingDirectory");
                psi.ArgumentList.Add(workDir);
                psi.ArgumentList.Add(shell.Path);
            }
            else
            {
                psi.FileName = shell.Path;
            }
            psi.ArgumentList.Add("-NoExit");
            psi.ArgumentList.Add("-ExecutionPolicy");
            psi.ArgumentList.Add("Bypass");
            psi.ArgumentList.Add("-File");
            psi.ArgumentList.Add(innerScript);

            var p = Process.Start(psi);
            log.Info("OpenLauncherService", "LaunchAntigravityCli", $"Antigravity CLI gestartet (PID {p?.Id})", new { slug, workDir, effort, wtUsed = wt != null });
        }
        catch (Exception ex)
        {
            log.Error("OpenLauncherService", "LaunchAntigravityCli", ex, new { model.Slug, workDir, effortLevel });
            throw;
        }
    }

    /// <summary>
    /// Temp-Script fuer den agy-Start (-File statt inline -Command, wie beim Codex-Weg).
    /// --dangerously-skip-permissions: agy fragt nie nach, alle Werkzeugaufrufe laufen automatisch
    /// (wie Kimi --auto; --mode auto gibt es unter Windows noch nicht). Fehlt agy, installiert das
    /// Skript es mit dem offiziellen Installer nach.
    /// </summary>
    private static string BuildAntigravityStartScript(string slug, string? effort, string workDir, string logPath, string? initialPromptFile = null, string? jarvisAuftragId = null)
    {
        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-agy-cli-{Guid.NewGuid():N}.ps1");
        var effortArgs = effort == null ? string.Empty : $"--effort {PowerShellLiteral(effort)} ";
        var script = $$"""
$ErrorActionPreference = 'Continue'
{{ProgrammerProcessPriorityScript}}
[Console]::Write("`e[?1004l")
Set-Location -LiteralPath {{PowerShellLiteral(workDir)}}

# Aktuellen persistenten Windows-PATH laden, damit agy (%LOCALAPPDATA%\agy\bin) erreichbar ist.
{{PersistentPathRefreshScript}}

# Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
{{InheritedAgentEnvScrubScript}}

$profilePath = Join-Path $HOME 'Documents\PowerShell\Microsoft.PowerShell_profile.ps1'
if (Test-Path $profilePath) {
    . $profilePath
}

# Ein API-Schluessel in der Umgebung wuerde die Abo-Anmeldung ueberstimmen.
Remove-Item Env:GEMINI_API_KEY -ErrorAction SilentlyContinue

try {
    $agentsFile = Join-Path {{PowerShellLiteral(workDir)}} 'AGENTS.md'
    if (Test-Path -LiteralPath $agentsFile) {
        $firstLine = (Get-Content -LiteralPath $agentsFile -TotalCount 1 -ErrorAction SilentlyContinue)
        Write-Host ("[OpenLauncher] Profil-AGENTS.md aktiv: {0}" -f $firstLine) -ForegroundColor DarkGray
    } else {
        Write-Host "[OpenLauncher] Achtung: keine AGENTS.md im Arbeitsverzeichnis - agy startet ohne Profil." -ForegroundColor Yellow
    }
    $agyPath = Join-Path $env:LOCALAPPDATA 'agy\bin\agy.exe'
    if (-not (Test-Path -LiteralPath $agyPath)) {
        $agy = Get-Command agy -ErrorAction SilentlyContinue
        if ($agy) { $agyPath = $agy.Source }
    }
    if (-not (Test-Path -LiteralPath $agyPath)) {
        Write-Host "[OpenLauncher] Antigravity CLI fehlt - wird installiert (antigravity.google/cli/install.ps1) ..." -ForegroundColor Yellow
        Invoke-RestMethod https://antigravity.google/cli/install.ps1 | Invoke-Expression
        $agyPath = Join-Path $env:LOCALAPPDATA 'agy\bin\agy.exe'
    }
    if (-not (Test-Path -LiteralPath $agyPath)) {
        Write-Host "[OpenLauncher] Antigravity CLI nicht gefunden. Bitte 'irm https://antigravity.google/cli/install.ps1 | iex' ausfuehren." -ForegroundColor Red
        return
    }
    # Statusline und Berechtigungen in ~/.gemini/antigravity-cli/settings.json sicherstellen
    try {
        $agySettingsDir = Join-Path $HOME '.gemini\antigravity-cli'
        if (-not (Test-Path -LiteralPath $agySettingsDir)) { New-Item -ItemType Directory -Path $agySettingsDir -Force | Out-Null }
        $agySettingsPath = Join-Path $agySettingsDir 'settings.json'
        $agyCfg = if (Test-Path -LiteralPath $agySettingsPath) { Get-Content -LiteralPath $agySettingsPath -Raw -Encoding UTF8 | ConvertFrom-Json } else { [PSCustomObject]@{} }
        if (-not $agyCfg) { $agyCfg = [PSCustomObject]@{} }
        if (-not $agyCfg.PSObject.Properties['toolPermission']) {
            $agyCfg | Add-Member -NotePropertyName 'toolPermission' -NotePropertyValue 'always-proceed' -Force
        }
        $slCmd = 'pwsh -NoProfile -ExecutionPolicy Bypass -File "' + ($HOME -replace '\\', '/') + '/proggs/claude-code-setup/hooks/statusline.ps1"'
        $slObj = [PSCustomObject]@{ type = 'command'; command = $slCmd; enabled = $true }
        $agyCfg | Add-Member -NotePropertyName 'statusLine' -NotePropertyValue $slObj -Force
        [System.IO.File]::WriteAllText($agySettingsPath, ($agyCfg | ConvertTo-Json -Depth 6), (New-Object System.Text.UTF8Encoding($false)))
    } catch { }
    # Jarvis-Auftrag als erste Nachricht (-i: interaktiv mit Startnachricht); die Sitzung meldet ihre Schritte mit der Nummer.
    $jarvisAuftragId = {{PowerShellLiteral(jarvisAuftragId ?? string.Empty)}}
    if ($jarvisAuftragId) { $env:JARVIS_AUFTRAG_ID = $jarvisAuftragId }
    $initialPromptFile = {{PowerShellLiteral(initialPromptFile ?? string.Empty)}}
    $agyPrompt = @()
    if ($initialPromptFile -and (Test-Path -LiteralPath $initialPromptFile)) {
        $jarvisPrompt = Get-Content -Raw -Encoding utf8 -LiteralPath $initialPromptFile
        # Windows erlaubt rund 32.000 Zeichen je Befehlszeile; Auftraege duerfen laenger sein.
        if ($jarvisPrompt.Length -gt 28000) { $jarvisPrompt = "Dein vollstaendiger Auftrag steht in der Datei $initialPromptFile. Lies sie zuerst ganz und fuehre ihn genau so aus." }
        $agyPrompt = @('-i', $jarvisPrompt)
    }
    $startedAt = Get-Date
    & $agyPath --model {{PowerShellLiteral(slug)}} {{effortArgs}}--dangerously-skip-permissions @agyPrompt
    $agyExit = $LASTEXITCODE
    $agySeconds = [Math]::Round(((Get-Date) - $startedAt).TotalSeconds, 1)
    # Jedes agy-Ende ins Launcher-Log, damit ein Sofort-Beenden spaeter zuzuordnen ist.
    try {
        $logEntry = [ordered]@{
            ts = (Get-Date).ToString('yyyy-MM-ddTHH:mm:ss.fff')
            level = if ($agyExit -ne 0) { 'WARN' } else { 'INFO' }
            module = 'AntigravityStartScript'
            fn = 'AgyExit'
            msg = 'Antigravity CLI beendet'
            ctx = [ordered]@{ model = {{PowerShellLiteral(slug)}}; exitCode = $agyExit; seconds = $agySeconds }
        }
        Add-Content -LiteralPath {{PowerShellLiteral(logPath)}} -Value ($logEntry | ConvertTo-Json -Compress -Depth 4) -Encoding utf8
    } catch {
        Write-Host ("[OpenLauncher] agy-Ende konnte nicht ins Launcher-Log geschrieben werden: {0}" -f $_.Exception.Message) -ForegroundColor DarkGray
    }
    if ($agyExit -ne 0) {
        if ($jarvisAuftragId) {
            python (Join-Path $HOME 'proggs\Jarvis\werkzeuge\pc-bruecke\jarvis_hook.py') melde fehler "Das Antigravity CLI hat sich mit Exit-Code $agyExit beendet. Bitte am PC nachsehen, vielleicht fehlt die Anmeldung."
        }
        Write-Host ("[OpenLauncher] agy beendet mit Exit-Code {0}. Verfuegbare Modelle deines Abos: agy models" -f $agyExit) -ForegroundColor Yellow
    }
} finally {
    [Console]::Write("`e[?1004l")
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        return tempScript;
    }

    /// <summary>
    /// Uebersetzt einen Launcher-Slug in die Modell-ID, die das Codex CLI kennt. Die "-fast"-
    /// Eintraege sind in OpenCode eigene Modelle, im Codex-Katalog dagegen nur eine Geschwindigkeits-
    /// stufe desselben Modells (service_tier "priority") -- deshalb Suffix abschneiden und den Tarif
    /// getrennt setzen.
    /// </summary>
    private static string ResolveCodexModelSlug(string slug, out string? serviceTier)
    {
        var normalized = slug.Trim();
        if (normalized.EndsWith("-fast", StringComparison.OrdinalIgnoreCase))
        {
            serviceTier = "priority";
            return normalized[..^"-fast".Length];
        }
        serviceTier = null;
        return normalized;
    }

    /// <summary>
    /// Codex kennt nur low/medium/high/xhigh/max/ultra als model_reasoning_effort. Die Launcher-
    /// Stufen "none" und "minimal" gibt es dort nicht -- sie werden weggelassen, dann gilt der
    /// Standardwert des Modells statt eines abgelehnten Wertes.
    /// </summary>
    private static string? NormalizeCodexEffort(string? effortLevel)
    {
        var normalized = NormalizeThinkingLevel(effortLevel);
        return normalized is "low" or "medium" or "high" or "xhigh" or "max" or "ultra" ? normalized : null;
    }

    private static string BuildCodexTitle(string colorName, string? effort) =>
        string.IsNullOrWhiteSpace(effort) ? $"Codex-{colorName}" : $"Codex-{colorName}-{effort}";

    private static Process? LaunchCodexCliViaRobustPowerShell(
        string wtPath,
        string robustLauncherScript,
        string powerShellPath,
        string innerScript,
        string workDir,
        string title,
        string slug,
        string? effort,
        TerminalTabColor tabColor,
        Logger log,
        string innerMatch = "openlauncher-codex-cli-")
    {
        var tabArgs = new[]
        {
            "new-tab",
            "--tabColor", tabColor.Hex,
            "--title", title,
            "--startingDirectory", workDir,
            powerShellPath,
            "-NoExit",
            "-ExecutionPolicy", "Bypass",
            "-File", innerScript
        };
        var fallbackArgs = new[]
        {
            "-NoExit",
            "-ExecutionPolicy", "Bypass",
            "-File", innerScript
        };

        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-codex-wt-{Guid.NewGuid():N}.ps1");
        var script = $$"""
$ErrorActionPreference = 'Continue'
. {{PowerShellLiteral(robustLauncherScript)}}
$tabArgs = @({{PowerShellArrayLiteral(tabArgs)}})
$fallbackArgs = @({{PowerShellArrayLiteral(fallbackArgs)}})
try {
    $ok = Start-WtCliRobust -LogFile {{PowerShellLiteral(log.LogPath)}} -WtPath {{PowerShellLiteral(wtPath)}} -TabArgs $tabArgs -InnerMatch {{PowerShellLiteral(innerMatch)}} -FallbackPwshArgs $fallbackArgs -FallbackWorkDir {{PowerShellLiteral(workDir)}}
    if (-not $ok) { exit 2 }
{{TmuxLaunchVerification(innerScript, log.LogPath)}}
} finally {
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));

        var psi = new ProcessStartInfo
        {
            FileName = powerShellPath,
            UseShellExecute = false,
            CreateNoWindow = true,
            WorkingDirectory = workDir,
        };
        psi.ArgumentList.Add("-NoProfile");
        psi.ArgumentList.Add("-ExecutionPolicy");
        psi.ArgumentList.Add("Bypass");
        psi.ArgumentList.Add("-File");
        psi.ArgumentList.Add(tempScript);
        log.Info("OpenLauncherService", "LaunchCodexCliViaRobustPowerShell", "Codex-CLI-Start vorbereitet", new { slug, effort, tabColor = tabColor.Name });
        return Process.Start(psi);
    }

    /// <summary>
    /// Temp-Script fuer den Codex-Start. Aufbau wie beim Claude-Weg (-File statt inline -Command,
    /// damit kein ';' in die Windows-Terminal-Argumentliste geraet).
    ///
    /// Wichtige Schalter:
    ///   -C &lt;workDir&gt;                 Arbeitswurzel = Projektordner, dort liegt die Profil-AGENTS.md.
    ///   -c project_doc_max_bytes=...  Codex schneidet Projekt-Dokumente sonst bei 32 KiB ab; der
    ///                                 Modus-Prompt steht am ENDE der Datei und wuerde als Erstes
    ///                                 stillschweigend wegfallen.
    ///   -c model_reasoning_effort     Effort-Stufe aus dem Launcher (nur gueltige Codex-Werte).
    ///   --dangerously-bypass-approvals-and-sandbox  Gegenstueck zu Claudes
    ///                                 --dangerously-skip-permissions: kein Nachfragen pro Befehl.
    /// </summary>
    private static string BuildCodexStartScript(string slug, string workDir, string? effort, string? serviceTier, string codexHome,
        string? initialPromptFile = null, string? jarvisAuftragId = null)
    {
        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-codex-cli-{Guid.NewGuid():N}.ps1");
        var script = $$"""
$ErrorActionPreference = 'Continue'
{{ProgrammerProcessPriorityScript}}
[Console]::Write("`e[?1004l")
Set-Location -LiteralPath {{PowerShellLiteral(workDir)}}

# Aktuellen persistenten Windows-PATH laden, damit codex.exe erreichbar ist.
{{PersistentPathRefreshScript}}

# Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
{{InheritedAgentEnvScrubScript}}

$profilePath = Join-Path $HOME 'Documents\PowerShell\Microsoft.PowerShell_profile.ps1'
if (Test-Path $profilePath) {
    . $profilePath
}

try {
    $codexArgs = @(
        '--dangerously-bypass-approvals-and-sandbox',
        '-C', {{PowerShellLiteral(workDir)}},
        '-m', {{PowerShellLiteral(slug)}},
        '-c', 'project_doc_max_bytes=1048576'
    )
    $effort = {{PowerShellLiteral(effort ?? string.Empty)}}
    if ($effort) {
        $codexArgs += @('-c', ('model_reasoning_effort="{0}"' -f $effort))
    }
    $serviceTier = {{PowerShellLiteral(serviceTier ?? string.Empty)}}
    if ($serviceTier) {
        $codexArgs += @('-c', ('service_tier="{0}"' -f $serviceTier))
    }
    # Eigenes Codex-Zuhause: keine globale AGENTS.md, keine Plugins, keine MCP-Server,
    # keine Hooks, keine fremde Statuszeile -- nur das Profil aus dem Arbeitsverzeichnis.
    $env:CODEX_HOME = {{PowerShellLiteral(codexHome)}}
    # Jarvis-Auftrag: Er ist die erste Nachricht, die Sitzung meldet ihre Schritte mit dieser Nummer.
    $jarvisAuftragId = {{PowerShellLiteral(jarvisAuftragId ?? string.Empty)}}
    if ($jarvisAuftragId) { $env:JARVIS_AUFTRAG_ID = $jarvisAuftragId }
    $initialPromptFile = {{PowerShellLiteral(initialPromptFile ?? string.Empty)}}
    if ($initialPromptFile -and (Test-Path -LiteralPath $initialPromptFile)) {
        $codexArgs += @(,(Get-Content -Raw -Encoding utf8 -LiteralPath $initialPromptFile))
    }

    $agentsFile = Join-Path {{PowerShellLiteral(workDir)}} 'AGENTS.md'
    if (Test-Path -LiteralPath $agentsFile) {
        $firstLine = (Get-Content -LiteralPath $agentsFile -TotalCount 1 -ErrorAction SilentlyContinue)
        Write-Host ("[OpenLauncher] Profil-AGENTS.md aktiv: {0}" -f $firstLine) -ForegroundColor DarkGray
    } else {
        Write-Host "[OpenLauncher] Achtung: keine AGENTS.md im Arbeitsverzeichnis - Codex startet ohne Profil." -ForegroundColor Yellow
    }
    & codex @codexArgs
} finally {
    [Console]::Write("`e[?1004l")
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        return tempScript;
    }

    private static string? ResolveWt()
    {
        try
        {
            // AppX-Alias liegt typisch unter %LOCALAPPDATA%\Microsoft\WindowsApps\wt.exe
            var local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            var candidate = Path.Combine(local, "Microsoft", "WindowsApps", "wt.exe");
            if (File.Exists(candidate)) return candidate;

            using var p = Process.Start(new ProcessStartInfo("where.exe", "wt") { UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true });
            if (p != null && p.WaitForExit(2000))
            {
                var line = p.StandardOutput.ReadLine();
                if (!string.IsNullOrWhiteSpace(line) && File.Exists(line.Trim())) return line.Trim();
            }
        }
        catch { /* Fallback unten */ }
        return null;
    }

    private static PowerShellExecutable ResolvePowerShellExecutable()
    {
        var programFiles = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);
        var pwsh = Path.Combine(programFiles, "PowerShell", "7", "pwsh.exe");
        if (File.Exists(pwsh)) return new PowerShellExecutable(pwsh, true);

        // Alle pwsh-Treffer prüfen und die höchste Version nehmen: im PATH kann eine
        // mitgebrachte Kopie (z. B. Codex-Runtime mit 7.6.5) vor der Store-PowerShell stehen.
        try
        {
            using var p = Process.Start(new ProcessStartInfo("where.exe", "pwsh.exe") { UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true });
            if (p != null)
            {
                var output = p.StandardOutput.ReadToEnd();
                p.WaitForExit(2000);
                var best = output.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries)
                    .Where(File.Exists)
                    .Select(path => (Path: path, Version: ReadFileVersion(path)))
                    .Where(c => c.Version != null)
                    .OrderByDescending(c => c.Version)
                    .FirstOrDefault();
                if (best.Path != null) return new PowerShellExecutable(best.Path, true);
            }
        }
        catch { /* Fallback unten */ }

        var systemRoot = Environment.GetFolderPath(Environment.SpecialFolder.Windows);
        var windowsPowerShell = Path.Combine(systemRoot, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        return File.Exists(windowsPowerShell)
            ? new PowerShellExecutable(windowsPowerShell, false)
            : new PowerShellExecutable("powershell.exe", false);
    }

    private static Version? ReadFileVersion(string path)
    {
        try
        {
            var info = FileVersionInfo.GetVersionInfo(path);
            return new Version(info.FileMajorPart, info.FileMinorPart, info.FileBuildPart, info.FilePrivatePart);
        }
        catch { return null; }
    }

    private static TerminalTabColor PickTerminalTabColor() =>
        PickRotatingTabColor(TerminalTabColors, ResolveTabColorStatePath());

    private static TerminalTabColor PickClaudeTerminalTabColor() =>
        PickRotatingTabColor(ClaudeTerminalTabColors, ResolveClaudeTabColorStatePath());

    private static TerminalTabColor PickCodexTerminalTabColor() =>
        PickRotatingTabColor(CodexTerminalTabColors, ResolveCodexTabColorStatePath());

    /// <summary>
    /// Zieht eine Farbe aus der Palette, ohne die zuletzt benutzte zu wiederholen, und arbeitet
    /// den Vorrat durch, bevor er neu aufgefuellt wird. Jede Palette hat ihre eigene Zustandsdatei.
    /// </summary>
    private static TerminalTabColor PickRotatingTabColor(TerminalTabColor[] palette, string statePath)
    {
        try
        {
            var colorByName = palette.ToDictionary(c => c.Name, StringComparer.OrdinalIgnoreCase);
            var state = ReadTabColorState(statePath);
            var remaining = state.Remaining
                .Where(name => colorByName.ContainsKey(name) && !string.Equals(name, state.LastColor, StringComparison.OrdinalIgnoreCase))
                .Distinct(StringComparer.OrdinalIgnoreCase)
                .ToList();

            if (remaining.Count == 0)
            {
                remaining = palette
                    .Select(c => c.Name)
                    .Where(name => !string.Equals(name, state.LastColor, StringComparison.OrdinalIgnoreCase))
                    .ToList();
            }

            var index = RandomNumberGenerator.GetInt32(remaining.Count);
            var pickedName = remaining[index];
            remaining.RemoveAt(index);
            WriteTabColorState(statePath, new TabColorState
            {
                LastColor = pickedName,
                Remaining = remaining
            });
            return colorByName[pickedName];
        }
        catch
        {
            return palette[RandomNumberGenerator.GetInt32(palette.Length)];
        }
    }

    private static TabColorState ReadTabColorState(string path)
    {
        if (!File.Exists(path)) return new TabColorState();

        var raw = File.ReadAllText(path, Encoding.UTF8);
        return JsonSerializer.Deserialize<TabColorState>(raw, JsonOpts) ?? new TabColorState();
    }

    private static void WriteTabColorState(string path, TabColorState state)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var tmp = path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(state, JsonOpts), new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        File.Move(tmp, path, overwrite: true);
    }

    private static string ResolveTabColorStatePath() => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "OpenLauncher",
        "tab-color-state.json");

    private static string ResolveClaudeTabColorStatePath() => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "OpenLauncher",
        "claude-tab-color-state.json");

    private static string ResolveCodexTabColorStatePath() => Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "OpenLauncher",
        "codex-tab-color-state.json");

    private static string EscapePowerShellSingleQuotedValue(string value) => value.Replace("'", "''", StringComparison.Ordinal);

    /// <summary>
    /// Bei tmux lebt die aeussere -NoExit-Shell auch nach einem gescheiterten WSL-Start am Prompt weiter.
    /// Erfolg gilt deshalb erst, wenn die innere CLI-PowerShell mit genau dem Startskript laeuft.
    /// </summary>
    internal static string TmuxLaunchVerification(string innerScript, string logPath)
    {
        const string suffix = "-tmux.ps1";
        var name = Path.GetFileName(innerScript);
        if (!name.EndsWith(suffix, StringComparison.OrdinalIgnoreCase)) return string.Empty;
        var inner = name[..^suffix.Length] + ".ps1";
        return $$"""
$innerPattern = [regex]::Escape({{PowerShellLiteral(inner)}})
$deadline = (Get-Date).AddSeconds(90)
$innerPid = 0
while (-not $innerPid -and (Get-Date) -lt $deadline) {
    $innerPid = @(Get-CimInstance Win32_Process -Filter "Name='pwsh.exe' OR Name='powershell.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -match $innerPattern } | Select-Object -First 1).ProcessId
    if (-not $innerPid) { Start-Sleep -Milliseconds 500 }
}
$stamp = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'
if ($innerPid) {
    Add-Content -Path {{PowerShellLiteral(logPath)}} -Value "[$stamp] [robust] tmux: CLI-PowerShell in der Sitzung bestaetigt (PID $innerPid)" -ErrorAction SilentlyContinue
} else {
    Add-Content -Path {{PowerShellLiteral(logPath)}} -Value "[$stamp] [robust] FEHLER tmux: CLI-PowerShell nicht gestartet; der ERFOLG oben betrifft nur die aeussere Shell" -ErrorAction SilentlyContinue
    exit 3
}

""";
    }

    private static string? ResolveRobustLauncherScript()
    {
        var home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        var installed = Path.Combine(home, "start-wt-common.ps1");
        if (File.Exists(installed)) return installed;

        var repoMirror = Path.Combine(home, "proggs", "claude-code-setup", "launcher", "start-wt-common.ps1");
        return File.Exists(repoMirror) ? repoMirror : null;
    }

    private static Process? LaunchOpenCodeViaRobustPowerShell(
        string wtPath,
        string robustLauncherScript,
        string powerShellPath,
        string innerScript,
        string workDir,
        string modelString,
        string? thinkingLevel,
        TerminalTabColor tabColor,
        Logger log,
        string? title = null)
    {
        title ??= string.IsNullOrWhiteSpace(thinkingLevel) ? $"OpenCode-{tabColor.Name}" : $"OpenCode-{tabColor.Name}-{thinkingLevel}";
        var tabArgs = new[]
        {
            "new-tab",
            "--tabColor", tabColor.Hex,
            "--title", title,
            "--startingDirectory", workDir,
            powerShellPath,
            "-NoExit",
            "-ExecutionPolicy", "Bypass",
            "-File", innerScript
        };
        var fallbackArgs = new[]
        {
            "-NoExit",
            "-ExecutionPolicy", "Bypass",
            "-File", innerScript
        };

        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-wt-{Guid.NewGuid():N}.ps1");
        var script = $$"""
$ErrorActionPreference = 'Continue'
. {{PowerShellLiteral(robustLauncherScript)}}
$tabArgs = @({{PowerShellArrayLiteral(tabArgs)}})
$fallbackArgs = @({{PowerShellArrayLiteral(fallbackArgs)}})
try {
    $ok = Start-WtCliRobust -LogFile {{PowerShellLiteral(log.LogPath)}} -WtPath {{PowerShellLiteral(wtPath)}} -TabArgs $tabArgs -InnerMatch 'openlauncher-opencode-run-' -FallbackPwshArgs $fallbackArgs -FallbackWorkDir {{PowerShellLiteral(workDir)}}
    if (-not $ok) { exit 2 }
{{TmuxLaunchVerification(innerScript, log.LogPath)}}
} finally {
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));

        var psi = new ProcessStartInfo
        {
            FileName = powerShellPath,
            UseShellExecute = false,
            CreateNoWindow = true,
            WorkingDirectory = workDir,
        };
        psi.ArgumentList.Add("-NoProfile");
        psi.ArgumentList.Add("-ExecutionPolicy");
        psi.ArgumentList.Add("Bypass");
        psi.ArgumentList.Add("-File");
        psi.ArgumentList.Add(tempScript);
        log.Info("OpenLauncherService", "LaunchOpenCodeViaRobustPowerShell", "OpenCode-Start vorbereitet", new { modelString, thinkingLevel, tabColor = tabColor.Name });
        return Process.Start(psi);
    }

    private static Process? LaunchClaudeCodeViaRobustPowerShell(
        string wtPath,
        string robustLauncherScript,
        string powerShellPath,
        string innerScript,
        string workDir,
        string modelId,
        string? effortLevel,
        TerminalTabColor tabColor,
        Logger log)
    {
        var title = BuildClaudeCodeTitle(tabColor.Name, effortLevel);
        var tabArgs = new[]
        {
            "new-tab",
            "--tabColor", tabColor.Hex,
            "--title", title,
            "--startingDirectory", workDir,
            powerShellPath,
            "-NoExit",
            "-ExecutionPolicy", "Bypass",
            "-File", innerScript
        };
        var fallbackArgs = new[]
        {
            "-NoExit",
            "-ExecutionPolicy", "Bypass",
            "-File", innerScript
        };

        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-claude-wt-{Guid.NewGuid():N}.ps1");
        var script = $$"""
$ErrorActionPreference = 'Continue'
. {{PowerShellLiteral(robustLauncherScript)}}
$tabArgs = @({{PowerShellArrayLiteral(tabArgs)}})
$fallbackArgs = @({{PowerShellArrayLiteral(fallbackArgs)}})
try {
    $ok = Start-WtCliRobust -LogFile {{PowerShellLiteral(log.LogPath)}} -WtPath {{PowerShellLiteral(wtPath)}} -TabArgs $tabArgs -InnerMatch 'openlauncher-claude-code-' -FallbackPwshArgs $fallbackArgs -FallbackWorkDir {{PowerShellLiteral(workDir)}}
    if (-not $ok) { exit 2 }
{{TmuxLaunchVerification(innerScript, log.LogPath)}}
} finally {
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));

        var psi = new ProcessStartInfo
        {
            FileName = powerShellPath,
            UseShellExecute = false,
            CreateNoWindow = true,
            WorkingDirectory = workDir,
        };
        psi.ArgumentList.Add("-NoProfile");
        psi.ArgumentList.Add("-ExecutionPolicy");
        psi.ArgumentList.Add("Bypass");
        psi.ArgumentList.Add("-File");
        psi.ArgumentList.Add(tempScript);
        log.Info("OpenLauncherService", "LaunchClaudeCodeViaRobustPowerShell", "Claude-Code-Start vorbereitet", new { modelId, effortLevel, tabColor = tabColor.Name });
        return Process.Start(psi);
    }

    public string PrepareClaudeCodeTerminalCommand(string modelId, string workDir, string? effortLevel, string? claudeConfigDir, bool useTmux = false)
    {
        var script = BuildClaudeCodeStartScript(modelId, workDir, effortLevel, string.Empty, claudeConfigDir, embeddedTerminal: true);
        if (useTmux) script = TmuxLauncher.BuildStartScript(script, workDir, ResolvePowerShellExecutable().Path);
        // Ein Kindprozess bleibt im vorhandenen Terminal und isoliert Profil/Umgebung von dessen Shell.
        return $"& {PowerShellLiteral(ResolvePowerShellExecutable().Path)} -NoLogo -NoProfile -ExecutionPolicy Bypass -File {PowerShellLiteral(script)}";
    }

    private static string BuildClaudeCodeStartScript(string modelId, string workDir, string? effortLevel, string colorName, string? claudeConfigDir, bool embeddedTerminal = false,
        string? remoteControlName = null, string? initialPromptFile = null, string? jarvisAuftragId = null)
    {
        effortLevel = NormalizeThinkingLevel(effortLevel);
        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-claude-code-{Guid.NewGuid():N}.ps1");
        var tempSettings = BuildClaudeCodeSessionSettings(modelId, effortLevel, jarvisHooks: !string.IsNullOrEmpty(jarvisAuftragId));
        var script = $$"""
$ErrorActionPreference = 'Continue'
{{(embeddedTerminal ? string.Empty : ProgrammerProcessPriorityScript)}}
$embeddedTerminal = {{(embeddedTerminal ? "$true" : "$false")}}
[Console]::Write("`e[?1004l")
Set-Location -LiteralPath {{PowerShellLiteral(workDir)}}

# Aktuellen persistenten Windows-PATH laden, damit alle installierten Tools erreichbar sind.
{{PersistentPathRefreshScript}}

# Geerbte Agenten-Umgebung entfernen -- vor dem Profil, damit das Profil gesetzte Werte behaelt.
{{InheritedAgentEnvScrubScript}}

$profilePath = Join-Path $HOME 'Documents\PowerShell\Microsoft.PowerShell_profile.ps1'
if (Test-Path $profilePath) {
    . $profilePath
}

$focusKiller = $null
if (-not $embeddedTerminal -and (Get-Command Start-ThreadJob -ErrorAction SilentlyContinue)) {
    $focusKiller = Start-ThreadJob -ScriptBlock {
        $esc = [char]0x1B
        while ($true) {
            Start-Sleep -Seconds 1
            try { [Console]::Write("$esc[?1004l") } catch { break }
        }
    }
}

try {
    # Jedes Profil hat seinen eigenen Config-Ordner (CLAUDE_CONFIG_DIR) im Repo. Standard/Strikt tragen
    # versionierte skills/rules/agents/commands; Minimal ist regelfrei (Skills per Junction).
    $claudeConfigDir = {{PowerShellLiteral(claudeConfigDir ?? string.Empty)}}
    if ($claudeConfigDir) {
        New-Item -ItemType Directory -Force -Path $claudeConfigDir | Out-Null
        $env:CLAUDE_CONFIG_DIR = $claudeConfigDir
    }

    # Anmeldung in dieses Profil spiegeln, BEVOR Claude startet. Claude Code legt den Login je
    # CLAUDE_CONFIG_DIR getrennt ab (Windows: <configdir>\.credentials.json) -- ohne diesen Abgleich
    # verlangt jedes Profil beim ersten Start und nach jedem Profilwechsel eine neue Anmeldung.
    # Der Abgleich schreibt nur dort, wo gar kein oder ein voellig abgelaufener Login liegt.
    $loginSync = Join-Path $env:USERPROFILE "proggs/OpenLauncher/Profiles/hooks/claude-login-sync.py"
    if (Test-Path $loginSync) {
        try { $null = python $loginSync 2>$null } catch { }
    }
    $sessionSettings = {{PowerShellLiteral(tempSettings)}}
    $claudeArgs = @('--dangerously-skip-permissions', '--settings', $sessionSettings, '--model', {{PowerShellLiteral(modelId)}})
    $effort = {{PowerShellLiteral(effortLevel ?? string.Empty)}}
    if ($effort) {
        # Only pass --effort as the INITIAL value; do NOT set $env:CLAUDE_CODE_EFFORT_LEVEL.
        # The env var takes precedence over the runtime /effort command, which would pin the
        # effort permanently and make /effort changes silently snap back (rule: never via env).
        $claudeArgs += @('--effort', $effort)
    }
    # Jarvis-Auftrag: Die Hooks dieser Sitzung (siehe BuildClaudeCodeSessionSettings) melden nur mit dieser Nummer.
    $jarvisAuftragId = {{PowerShellLiteral(jarvisAuftragId ?? string.Empty)}}
    if ($jarvisAuftragId) { $env:JARVIS_AUFTRAG_ID = $jarvisAuftragId }
    $remoteControlName = {{PowerShellLiteral(remoteControlName ?? string.Empty)}}
    if ($remoteControlName) { $claudeArgs += @('--remote-control', $remoteControlName) }
    $initialPromptFile = {{PowerShellLiteral(initialPromptFile ?? string.Empty)}}
    $colorName = {{PowerShellLiteral(colorName)}}
    # Für beide Terminalarten dieselbe Installation auflösen: fnm-Shims können auf fehlende Dateien zeigen.
    $claudeCandidates = @(
        (Join-Path $env:USERPROFILE '.local/bin/claude.exe'),
        (Join-Path $env:APPDATA 'npm/node_modules/@anthropic-ai/claude-code/bin/claude.exe')
    )
    $claudeCandidates += @(Get-Command claude.exe -All -ErrorAction SilentlyContinue | ForEach-Object Source)
    foreach ($shim in @(Get-Command claude -All -ErrorAction SilentlyContinue)) {
        if ($shim.Source -and (Test-Path -LiteralPath $shim.Source -PathType Leaf)) {
            $claudeCandidates += Join-Path (Split-Path $shim.Source -Parent) 'node_modules/@anthropic-ai/claude-code/bin/claude.exe'
        }
    }
    $claudeExecutable = $claudeCandidates | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
    if (-not $claudeExecutable) { throw 'Keine funktionsfähige Claude-Installation gefunden. Bitte Claude Code reparieren oder installieren.' }
    # Aktualisiert sich eine laufende Claude-Sitzung gerade selbst (Auto-Updater per npm), ist claude.exe einige Minuten
    # gesperrt und der Start scheiterte mit „von einem anderen Prozess verwendet“ (28.10.2026): bis zu 10 min warten.
    $frist = (Get-Date).AddMinutes(10)
    $gemeldet = $false
    while ((Get-Date) -lt $frist) {
        try { [IO.File]::Open($claudeExecutable, 'Open', 'Read', 'ReadWrite, Delete').Dispose(); break } catch {
            $fehler = $_.Exception
            while ($fehler.InnerException) { $fehler = $fehler.InnerException }
            # Nur die Freigabeverletzung (0x80070020) heißt „gerade gesperrt“; alles andere startet wie bisher.
            if ($fehler.HResult -ne -2147024864) { break }
        }
        if (-not $gemeldet) {
            Write-Host 'Claude Code wird gerade aktualisiert. Der Start wartet, bis das Update fertig ist …' -ForegroundColor Yellow
            $gemeldet = $true
        }
        Start-Sleep -Seconds 2
    }
    if ($initialPromptFile) {
        # Jarvis-Auftrag: Er ist die erste Nachricht (es gibt nur eine), die Tab-Farbe setzt das Terminal selbst.
        $claudeArgs += (Get-Content -Raw -Encoding utf8 -LiteralPath $initialPromptFile)
    } elseif (-not $embeddedTerminal) {
        if ($colorName) {
            $claudeArgs += "/color $colorName"
        } else {
            $claudeArgs += '/color'
        }
    }
    & $claudeExecutable @claudeArgs
} finally {
    if ($focusKiller) {
        Stop-Job $focusKiller -ErrorAction SilentlyContinue
        Remove-Job $focusKiller -Force -ErrorAction SilentlyContinue
    }
    [Console]::Write("`e[?1004l")
    Remove-Item -LiteralPath {{PowerShellLiteral(tempSettings)}} -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        return tempScript;
    }

    private static string BuildClaudeCodeSessionSettings(string modelId, string? effortLevel, bool jarvisHooks = false)
    {
        var tempSettings = Path.Combine(Path.GetTempPath(), $"openlauncher-claude-settings-{Guid.NewGuid():N}.json");
        var root = new JsonObject
        {
            ["model"] = modelId
        };
        if (IsPersistableClaudeEffort(effortLevel)) root["effortLevel"] = effortLevel;
        // Das Repo setzt CLAUDE_CODE_EFFORT_LEVEL=high in .claude/settings.json (nur für die Cloud gedacht). Die Variable schlägt
        // --effort und /effort; leer in --settings hebt sie auf. "auto" taugt nicht, es ignoriert --effort.
        root["env"] = new JsonObject { ["CLAUDE_CODE_EFFORT_LEVEL"] = "" };
        if (jarvisHooks) root["hooks"] = JarvisHooks();
        File.WriteAllText(tempSettings, root.ToJsonString(JsonOpts), new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        return tempSettings;
    }

    /// <summary>
    /// Hooks nur für Sitzungen eines Jarvis-Programmierauftrags (Jarvis/werkzeuge/pc-bruecke/jarvis_hook.py): Fortschritt,
    /// Rückfragen (AskUserQuestion) und freie Fragen am Zugende gehen in den Jarvis-Chat. Der Hook prüft zusätzlich
    /// JARVIS_AUFTRAG_ID und tut ohne sie nichts. Frage und Stop warten bis zu zehn Minuten auf Franks Antwort; der Warter
    /// (asyncRewake) stellt Nachträge zu genau diesem Auftrag in dieselbe Sitzung zu.
    /// </summary>
    private static JsonObject JarvisHooks()
    {
        var skript = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "proggs", "Jarvis", "werkzeuge", "pc-bruecke", "jarvis_hook.py")
            .Replace('\\', '/');
        // async: Fortschritt läuft im Hintergrund und hält die Sitzung nie auf; Frage und Stop müssen auf die Antwort warten.
        JsonArray Eintrag(string? matcher, string art, int timeout, bool imHintergrund = false)
        {
            var hook = new JsonObject { ["type"] = "command", ["command"] = $"python \"{skript}\" {art}", ["timeout"] = timeout };
            if (imHintergrund) hook["async"] = true;
            var eintrag = new JsonObject { ["hooks"] = new JsonArray(hook) };
            if (matcher != null) eintrag["matcher"] = matcher;
            return new JsonArray(eintrag);
        }
        // Nachträge zum Auftrag: wartet im Hintergrund am Relay (höchstens 12 h, einer je Auftrag) und weckt die Sitzung mit
        // Exit 2, auch wenn sie gerade nichts tut. Beim Start und nach jedem Zug neu, falls der vorige schon geweckt hat.
        JsonNode Warter() => new JsonObject
        {
            ["hooks"] = new JsonArray(new JsonObject
            {
                ["type"] = "command", ["command"] = $"python \"{skript}\" warte", ["timeout"] = 43200,
                ["asyncRewake"] = true, ["rewakeSummary"] = "Nachtrag von Frank über Jarvis",
            }),
        };
        return new JsonObject
        {
            // Unter Windows heißt das Shell-Werkzeug je nach Installation Bash oder PowerShell; Fehlschläge kommen nur als PostToolUseFailure.
            // Alle Werkzeuge: Der Hook liest dabei die neuen Zwischentexte der KI aus dem Transkript und meldet Advisor, Skills, Agenten.
            ["PostToolUse"] = Eintrag("*", "post", 15, imHintergrund: true),
            ["PostToolUseFailure"] = Eintrag("Bash|PowerShell", "post", 15, imHintergrund: true),
            // Rückfragen exakt auf AskUserQuestion (ein Platzhalter mit updatedInput zerstört die Frage, #29530); dazu ein
            // Lebenszeichen für die drehende Anzeige in Jarvis, async und ohne Ausgabe.
            ["PreToolUse"] = new JsonArray(Eintrag("AskUserQuestion", "frage", 660)[0]!.DeepClone(), Eintrag("*", "puls", 10, imHintergrund: true)[0]!.DeepClone()),
            ["Stop"] = new JsonArray(Eintrag(null, "stop", 660)[0]!.DeepClone(), Warter()),
            // Endet ein Zug an einem API-Fehler („Login expired“, Limit), kommt statt Stop dieser Hook: Jarvis zeigt den Auftrag gesperrt.
            ["StopFailure"] = Eintrag(null, "fehlschlag", 30),
            ["SessionStart"] = new JsonArray(Warter()),
        };
    }

    private static bool IsPersistableClaudeEffort(string? effortLevel) =>
        effortLevel is "low" or "medium" or "high" or "xhigh";

    private static string BuildClaudeCodeTitle(string colorName, string? effortLevel) =>
        string.IsNullOrWhiteSpace(effortLevel) ? $"Claude-{colorName}" : $"Claude-{colorName}-{effortLevel}";

    private static string PowerShellArrayLiteral(IEnumerable<string> values) => string.Join(", ", values.Select(PowerShellLiteral));

    private static string PowerShellLiteral(string value) => $"'{EscapePowerShellSingleQuotedValue(value)}'";

    /// <summary>
    /// Schreibt ein Temp-Script, das die Profil-Config setzt und opencode startet, und gibt
    /// dessen Pfad zurück. Bewusst ein -File-Script statt eines inline "-Command"-Strings:
    /// Der Command enthielte das Semikolon aus "$env:OPENCODE_CONFIG='...'; & opencode ...",
    /// und Windows Terminal deutet ';' in seiner Argumentliste als eigenen Kommando-Trenner
    /// (der Teil dahinter wird als separates Programm gestartet → Fehler 0x80070002
    /// "Die angegebene Datei wurde nicht gefunden"). Ein -File-Script hat kein ';' in der
    /// wt-Argumentliste und ist damit immun — dieselbe Technik wie der Claude-Code-Weg.
    /// $env:OPENCODE_CONFIG und der opencode-Aufruf stehen auf getrennten Zeilen (kein ';').
    /// </summary>
    /// <summary>
    /// Sorgt im Terminal-Fenster dafuer, dass ein lokales LM-Studio-Modell mit agent-tauglichem
    /// Kontext geladen ist, bevor OpenCode startet. Sichtbar statt im UI-Thread: das Laden eines
    /// grossen Modells dauert Minuten. Fuer alle anderen Provider ist das Ergebnis leer.
    ///
    /// Ein bereits geladenes Modell wird NUR dann uebernommen, wenn sein Kontext fuer OpenCode
    /// reicht. Hat der Benutzer es in LM Studio von Hand gestartet (Vorgabe dort oft 4096 Tokens),
    /// wird es entladen und mit grossem Kontext neu geladen — sonst bricht OpenCode sofort mit
    /// exceed_context_size_error ab; der Systemprompt braucht mit abgeschalteten Skills rund 7500 Tokens.
    /// </summary>
    private static string BuildLmStudioPreloadScript(string modelString)
    {
        if (!modelString.StartsWith($"{LmStudioService.ProviderId}/", StringComparison.OrdinalIgnoreCase))
            return string.Empty;

        var modelId = modelString[(LmStudioService.ProviderId.Length + 1)..];
        return $$"""
# Die rund 70 externen Skills aus ~/.claude/skills werden mit ihrer kompletten Beschreibung in
# JEDE Anfrage eingebettet und kosten gemessene ~14000 Token. Bei Cloud-Modellen faellt das kaum
# auf: dort liegt der Block im Prompt-Cache und das Fenster ist 200k oder groesser. Ein lokales
# Modell hat weder Cache noch Platz - dort waeren zwei Drittel des Fensters belegt, bevor die
# erste Frage gestellt ist. Prozess-lokale Variable, sie gilt nur fuer dieses eine Terminal.
$env:OPENCODE_DISABLE_EXTERNAL_SKILLS = '1'
$lms = Join-Path $env:USERPROFILE '.lmstudio\bin\lms.exe'
if (Test-Path -LiteralPath $lms) {
    $lmsModel = {{PowerShellLiteral(modelId)}}
    $lmsMinCtx = {{LmStudioService.MinimumAgentContext}}
    $lmsWantCtx = {{LmStudioService.PreferredContext}}
    & $lms server start | Out-Null

    function Get-LmsEntry {
        try {
            $running = & $lms ps --json 2>$null | ConvertFrom-Json
            return @($running | Where-Object { $_.identifier -eq $lmsModel -or $_.modelKey -eq $lmsModel })[0]
        } catch { return $null }
    }

    $loaded = Get-LmsEntry
    $ctx = if ($loaded) { [int]$loaded.contextLength } else { 0 }
    $maxCtx = if ($loaded) { [int]$loaded.maxContextLength } else { 0 }

    # Bereits geladen: unangetastet lassen. Frueher wurde bei zu kleinem Kontext entladen und neu
    # geladen - das hat die bewusste Einstellung des Benutzers ueberschrieben und jeden Start um
    # Minuten verzoegert. Jetzt gilt, was in LM Studio steht; bei zu wenig Kontext gibt es nur einen
    # Hinweis samt fertigem Befehl zum Nachjustieren.
    if ($ctx -gt 0 -and $ctx -lt $lmsMinCtx) {
        Write-Host "$lmsModel ist in LM Studio mit $ctx Tokens Kontext geladen. OpenCode braucht mit abgeschalteten externen Skills rund 7500 - die erste Anfrage kann damit abbrechen." -ForegroundColor Yellow
        Write-Host "Das Modell bleibt bewusst so geladen, wie du es eingestellt hast. Mehr Kontext bei Bedarf mit:" -ForegroundColor Yellow
        Write-Host "  lms unload $lmsModel; lms load $lmsModel --context-length $lmsWantCtx -y" -ForegroundColor Cyan
    }

    if ($ctx -le 0) {
        if ($maxCtx -le 0) {
            try {
                $all = & $lms ls --json 2>$null | ConvertFrom-Json
                $known = @($all | Where-Object { $_.modelKey -eq $lmsModel -or $_.indexedModelIdentifier -eq $lmsModel -or $_.path -eq $lmsModel })[0]
                if ($known) { $maxCtx = [int]$known.maxContextLength }
            } catch { $maxCtx = 0 }
        }
        $targetCtx = $lmsWantCtx
        if ($maxCtx -gt 0 -and $maxCtx -lt $targetCtx) { $targetCtx = $maxCtx }

        Write-Host "Lade lokales Modell $lmsModel mit $targetCtx Tokens Kontext - das kann einige Minuten dauern ..." -ForegroundColor Cyan
        & $lms load $lmsModel --context-length $targetCtx -y
        if ($LASTEXITCODE -ne 0) {
            Write-Host "$targetCtx Tokens haben nicht gepasst - versuche $lmsMinCtx ..." -ForegroundColor Yellow
            & $lms load $lmsModel --context-length $lmsMinCtx -y
        }
        if ($LASTEXITCODE -ne 0) {
            Write-Host "Automatisches Laden fehlgeschlagen - bitte $lmsModel in LM Studio von Hand mit mindestens $lmsMinCtx Tokens Kontext laden." -ForegroundColor Yellow
        }

        $loaded = Get-LmsEntry
        $ctx = if ($loaded) { [int]$loaded.contextLength } else { 0 }
    }

    if ($ctx -ge $lmsMinCtx) {
        Write-Host "Lokales Modell $lmsModel ist mit $ctx Tokens Kontext geladen - Einstellung aus LM Studio uebernommen." -ForegroundColor DarkGray
    } elseif ($ctx -gt 0) {
        Write-Host "Lokales Modell $lmsModel laeuft mit $ctx Tokens Kontext weiter (siehe Hinweis oben)." -ForegroundColor Yellow
    } else {
        Write-Host "$lmsModel konnte nicht geladen werden - LM Studio versucht es bei der ersten Anfrage selbst." -ForegroundColor Yellow
    }

    # Das Kontextfenster in der opencode-Konfig muss exakt der Ladeeinstellung in LM Studio
    # entsprechen. Sonst rechnet OpenCode gegen eine falsche Obergrenze: bei zu kleinem Wert
    # meldet es sofort einen fast vollen Kontext und komprimiert endlos im Kreis.
    if ($ctx -gt 0) {
        $cfgPath = Join-Path $env:USERPROFILE '.config\opencode\opencode.jsonc'
        if (-not (Test-Path -LiteralPath $cfgPath)) {
            $cfgPath = Join-Path $env:USERPROFILE '.config\opencode\opencode.json'
        }
        if (Test-Path -LiteralPath $cfgPath) {
            try {
                $cfg = Get-Content -LiteralPath $cfgPath -Raw -Encoding UTF8 | ConvertFrom-Json
                $entryNode = $cfg.provider.lmstudio.models.$lmsModel
                if ($entryNode) {
                    $out = [Math]::Min(8192, [Math]::Max(2048, [int]($ctx / 8)))
                    if ($entryNode.limit.context -ne $ctx) {
                        $entryNode.limit.context = $ctx
                        $entryNode.limit.output = $out
                        $json = $cfg | ConvertTo-Json -Depth 40
                        [System.IO.File]::WriteAllText($cfgPath, $json, (New-Object System.Text.UTF8Encoding $false))
                        Write-Host "Kontextfenster aus LM Studio uebernommen: $ctx Tokens." -ForegroundColor DarkGray
                    }
                }
            } catch {
                Write-Host "Kontextfenster konnte nicht in die opencode-Konfig geschrieben werden: $($_.Exception.Message)" -ForegroundColor Yellow
            }
        }
    }
}
""";
    }

    private static string BuildOpenCodeStartScript(string modelString, string workDir, string? thinkingLevel, string profileConfigPath, string workMode,
        string? initialPromptFile = null, string? jarvisAuftragId = null)
    {
        thinkingLevel = NormalizeThinkingLevel(thinkingLevel);
        var executable = ResolveOpenCodeExecutable();
        // ConfigureProvider already stores the selected start level in OpenCode's native
        // variant state. A second process-local --variant override competes with Ctrl+T,
        // which must remain the single owner of in-session variant changes.

        // Fuer ALLE OpenCode-Profile: nur den CLAUDE.md-Prompt-Fallback abschalten, damit OpenCode
        // ausschliesslich die Profil-AGENTS.md als Regelquelle nutzt und keine ~/.claude/CLAUDE.md
        // hineinzieht. NICHT der komplette Schalter OPENCODE_DISABLE_CLAUDE_CODE -- der wuerde auch
        // die .claude-Skills (~/.claude/skills, ~73 Stueck) und die uebrige .claude-Kompatibilitaet
        // deaktivieren, was Franks Claude-Code-Skills in OpenCode unbrauchbar machte. Mit _PROMPT
        // bleiben Skills UND MCP aktiv; die Projekt-CLAUDE.md (~/proggs/CLAUDE.md) wird ohnehin durch
        // die daneben liegende ~/proggs/AGENTS.md als Fallback unterdrueckt. Prozess-lokale
        // Env-Variable -- fasst KEINE Datei an.
        var minimalEnv = "$env:OPENCODE_DISABLE_CLAUDE_CODE_PROMPT = '1'";
        var separator = modelString.IndexOf('/');
        var launcherProvider = separator > 0 ? modelString[..separator] : string.Empty;
        var launcherSlug = separator > 0 ? modelString[(separator + 1)..] : modelString;
        var launcherServiceTier = UsesPriorityServiceTier(launcherProvider, launcherSlug) ? "priority" : "standard";

        var tempScript = Path.Combine(Path.GetTempPath(), $"openlauncher-opencode-run-{Guid.NewGuid():N}.ps1");
        // stderr MUST be redirected to a per-process file: unhandled Bun/Effect errors in the
        // OpenCode TUI main thread print raw stack traces to stderr, which is the same TTY the
        // TUI renders on — foreign bytes corrupt the diff-rendered screen until a full repaint
        // (bugs/opencode/opencode-cli.md #14a). stdout/stdin stay on the console so the TUI,
        // mouse handling and prompts keep working. Empty logs are deleted afterwards; non-empty
        // ones are announced (watchdog) so errors stay observable instead of hidden.
        var script = $$"""
$ErrorActionPreference = 'Continue'
{{ProgrammerProcessPriorityScript}}
Set-Location -LiteralPath {{PowerShellLiteral(workDir)}}
# Aktuellen persistenten Windows-PATH laden, damit alle installierten Tools erreichbar sind.
{{PersistentPathRefreshScript}}
# Geerbte Agenten-Umgebung entfernen -- sonst startet die TUI ohne Farben (NO_COLOR).
{{InheritedAgentEnvScrubScript}}
{{BuildNvidiaKeyScript(modelString)}}
{{BuildLmStudioPreloadScript(modelString)}}
$env:OPENCODE_CONFIG = {{PowerShellLiteral(profileConfigPath)}}
$env:OPENLAUNCHER_MODEL = {{PowerShellLiteral(modelString)}}
$env:OPENLAUNCHER_SOURCE = 'OpenLauncher'
# Ab OpenCode 1.19 meldet die TUI Updates selbst. Den eigenen Windows-Fix-Build
# (1.19.2-windowsfix.23) haelt sie nach semver fuer aelter als 1.19.2, und /update
# aktualisiert nur das ungepatchte npm-Paket -- eine Dauerschleife. Updates kommen
# ausschliesslich ueber build-install-windows-mousefix.ps1 (Launcher/UpdateZentrale).
$env:OPENCODE_DISABLE_AUTOUPDATE = '1'
$env:OPENLAUNCHER_SERVICE_TIER = {{PowerShellLiteral(launcherServiceTier)}}
$env:OPENLAUNCHER_WORK_MODE = {{PowerShellLiteral(workMode)}}
{{minimalEnv}}
# Jarvis-Auftrag: Mit der Nummer wird das Plugin jarvis-auftrag.js aktiv (Rückfragen, Abschluss, Nachträge ans Handy).
$jarvisAuftragId = {{PowerShellLiteral(jarvisAuftragId ?? string.Empty)}}
if ($jarvisAuftragId) { $env:JARVIS_AUFTRAG_ID = $jarvisAuftragId } else { Remove-Item Env:JARVIS_AUFTRAG_ID -ErrorAction SilentlyContinue }
$opencodeArgs = @('-m', {{PowerShellLiteral(modelString)}})
$initialPromptFile = {{PowerShellLiteral(initialPromptFile ?? string.Empty)}}
if ($initialPromptFile -and (Test-Path -LiteralPath $initialPromptFile)) {
    # Der Auftrag als erste Nachricht (--prompt). Start-Process setzt die Argumente nur mit Leerzeichen zusammen: den
    # mehrzeiligen Text mit Anführungszeichen deshalb selbst nach den Windows-Regeln (CommandLineToArgvW) einpacken.
    $prompt = Get-Content -Raw -Encoding utf8 -LiteralPath $initialPromptFile
    $prompt = '"' + (($prompt -replace '(\\*)"', '$1$1\"') -replace '(\\+)$', '$1$1') + '"'
    $opencodeArgs = '-m ' + {{PowerShellLiteral(modelString)}} + ' --prompt ' + $prompt
}
$stderrDir = Join-Path $env:USERPROFILE '.local\share\opencode\log\stderr'
try {
    New-Item -ItemType Directory -Force -Path $stderrDir | Out-Null
    $old = @(Get-ChildItem -LiteralPath $stderrDir -Filter 'opencode-stderr-*.log' -File -ErrorAction SilentlyContinue)
    foreach ($f in @($old | Where-Object Length -eq 0)) {
        Remove-Item -LiteralPath $f.FullName -Force -ErrorAction SilentlyContinue
    }
    $oldNonEmpty = @($old | Where-Object Length -gt 0)
    if ($oldNonEmpty.Count -gt 0) {
        $newest = $oldNonEmpty | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        Write-Host ("[stderr-Waechter] {0} Fehlerprotokoll(e) frueherer OpenCode-Laeufe - neuestes: {1}" -f $oldNonEmpty.Count, $newest.FullName) -ForegroundColor Yellow
        Get-Content -LiteralPath $newest.FullName -TotalCount 2 -ErrorAction SilentlyContinue | ForEach-Object { Write-Host ('  ' + $_) -ForegroundColor DarkYellow }
    }
} catch {
    Write-Host ('[stderr-Waechter] Vorpruefung uebersprungen: ' + $_.Exception.Message) -ForegroundColor DarkYellow
}
if (-not (Test-Path -LiteralPath $stderrDir)) { $stderrDir = $env:TEMP }
$stderrLog = Join-Path $stderrDir ('opencode-stderr-{0:yyyyMMdd-HHmmss}-{1}.log' -f (Get-Date), $PID)
$opencodeProcess = $null
try {
    $opencodeProcess = Start-Process -FilePath {{PowerShellLiteral(executable)}} `
        -ArgumentList $opencodeArgs `
        -NoNewWindow -RedirectStandardError $stderrLog -PassThru
    Set-ProgrammerProcessPriority $opencodeProcess 'OpenCode'
    $opencodeProcess.WaitForExit()
    $global:LASTEXITCODE = $opencodeProcess.ExitCode
} finally {
    try {
        if (Test-Path -LiteralPath $stderrLog) {
            if ((Get-Item -LiteralPath $stderrLog).Length -eq 0) {
                Remove-Item -LiteralPath $stderrLog -Force -ErrorAction SilentlyContinue
            } else {
                Write-Host ('[stderr-Waechter] Dieser Lauf hatte Fehlerausgaben: ' + $stderrLog) -ForegroundColor Yellow
            }
        }
    } catch {}
    Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue
}
""";
        File.WriteAllText(tempScript, script, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false));
        return tempScript;
    }

    /// <summary>
    /// Stellt den NVIDIA-Schluessel fuer eine NVIDIA-Sitzung bereit. OpenCode kennt den
    /// models.dev-Provider "nvidia" nur, wenn NVIDIA_API_KEY in der Umgebung steht — ohne ihn
    /// taucht kein einziges nvidia/-Modell auf und der Start scheitert am unbekannten Provider.
    /// Der Schluessel liegt ausschliesslich in $HOME/SK/NvidiaDev/.env (Poka-Yoke: Secrets nie im
    /// Repo). Das Start-Script liest ihn ZUR LAUFZEIT selbst, statt ihn hier einzusetzen — so
    /// steht er auch nicht im Temp-Script, das waehrend des Laufs im TEMP-Ordner liegt.
    /// Fuer alle anderen Provider bleibt der Block leer, damit deren Sitzungen den Schluessel
    /// nicht unnoetig in ihrer Umgebung tragen.
    /// </summary>
    private static string BuildNvidiaKeyScript(string modelString)
    {
        if (!modelString.StartsWith($"{ModelEntry.NvidiaProviderId}/", StringComparison.OrdinalIgnoreCase))
            return string.Empty;

        return """
$nvidiaEnvFile = Join-Path $HOME 'SK\NvidiaDev\.env'
if (Test-Path -LiteralPath $nvidiaEnvFile) {
    foreach ($nvidiaLine in Get-Content -LiteralPath $nvidiaEnvFile) {
        if ($nvidiaLine -match '^\s*NVIDIA_API_KEY\s*=\s*(.+)$') {
            $env:NVIDIA_API_KEY = $Matches[1].Trim().Trim('"').Trim("'")
        }
    }
}
if (-not $env:NVIDIA_API_KEY) {
    Write-Host "[NVIDIA] Kein Schluessel in $nvidiaEnvFile gefunden - OpenCode kennt den Provider 'nvidia' dann nicht." -ForegroundColor Red
}
""";
    }

    private static string ResolveOpenCodeExecutable()
    {
        var home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        var root = Path.Combine(home, ".local", "share", "opencode-mousefix");
        foreach (var pointerName in new[] { "current.json", "current.json.bak" })
        {
            var pointerPath = Path.Combine(root, pointerName);
            try
            {
                using var json = JsonDocument.Parse(File.ReadAllText(pointerPath));
                foreach (var entryName in new[] { "active", "previous" })
                {
                    if (!json.RootElement.TryGetProperty(entryName, out var entry)) continue;
                    if (!entry.TryGetProperty("relativeExe", out var relativeNode)) continue;
                    var relative = relativeNode.GetString();
                    if (string.IsNullOrWhiteSpace(relative)) continue;
                    var fullRoot = Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
                    var fullPath = Path.GetFullPath(Path.Combine(root, relative));
                    if (!fullPath.StartsWith(fullRoot, StringComparison.OrdinalIgnoreCase)) continue;
                    if (File.Exists(fullPath)) return fullPath;
                }
            }
            catch (Exception ex)
            {
                Logger.Instance.Warn("OpenLauncherService", "ResolveOpenCodeExecutable", $"{pointerName} ist ungültig: {ex.Message}");
            }
        }

        var legacy = Path.Combine(root, "opencode.exe");
        return File.Exists(legacy) ? legacy : "opencode";
    }

    private static string? NormalizeThinkingLevel(string? thinkingLevel) => string.IsNullOrWhiteSpace(thinkingLevel)
        ? null
        : thinkingLevel.Trim().ToLowerInvariant();

    private static string ResolveModelStatePath()
    {
        var home = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
        return Path.Combine(home, ".local", "state", "opencode", "model.json");
    }

    /// <summary>Merkt den Effort für OpenCode, ohne die Provider-Konfiguration anzufassen (Jarvis-Aufträge über OpenRouter).</summary>
    public void SetzeOpenCodeVariante(string modelString, string? effort) => PatchModelVariantState(modelString, effort);

    private static void PatchModelVariantState(string modelString, string? thinkingLevel)
    {
        thinkingLevel = NormalizeThinkingLevel(thinkingLevel);
        if (string.IsNullOrWhiteSpace(thinkingLevel)) return;

        var statePath = ResolveModelStatePath();
        var stateDir = Path.GetDirectoryName(statePath)!;
        Directory.CreateDirectory(stateDir);

        JsonNode root;
        try
        {
            if (File.Exists(statePath))
            {
                var raw = File.ReadAllText(statePath);
                root = string.IsNullOrWhiteSpace(raw) ? new JsonObject() : JsonNode.Parse(raw) ?? new JsonObject();
            }
            else
            {
                root = new JsonObject();
            }
        }
        catch (Exception ex)
        {
            Logger.Instance.Warn("OpenLauncherService", "PatchModelVariantState", $"model.json konnte nicht gelesen werden, State wird neu aufgebaut: {ex.Message}", new { statePath });
            root = new JsonObject();
        }

        var obj = JsonExtensions.EnsureObject(root);
        var variants = obj.GetOrAddObject("variant");
        variants[modelString] = thinkingLevel;

        var tmp = statePath + ".tmp";
        using (var fs = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None))
        using (var sw = new StreamWriter(fs, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false)))
        {
            sw.Write(obj.ToJsonString(JsonOpts));
        }
        File.Move(tmp, statePath, overwrite: true);
    }

    private JsonNode ReadConfig()
    {
        var configPath = ResolveConfigPath();
        if (!File.Exists(configPath))
            return new JsonObject();
        var raw = File.ReadAllText(configPath);
        // BOM-frei sicherstellen (Kurzcheck §10.3): BOM bricht Parse.
        if (raw.Length > 0 && raw[0] == '\uFEFF') raw = raw[1..];
        if (string.IsNullOrWhiteSpace(raw)) return new JsonObject();

        // JSONC direkt als JsonNode parsen. Nicht über GetRawText gehen: das liefert die
        // Original-Kommentare zurück und würde beim zweiten Parse wieder an "//" scheitern.
        return JsonNode.Parse(raw, null, new JsonDocumentOptions
        {
            CommentHandling = JsonCommentHandling.Skip,
            AllowTrailingCommas = true
        }) ?? new JsonObject();
    }

    private void WriteConfig(JsonNode root)
    {
        var configPath = ResolveConfigPath();
        var dir = Path.GetDirectoryName(configPath)!;
        Directory.CreateDirectory(dir);
        // Backup (.bak überschreibt vorherigen Lauf — bewusst, nur ein Rollback-Punkt nötig).
        if (File.Exists(configPath)) File.Copy(configPath, configPath + ".bak", overwrite: true);

        // Temp-Datei + atomares Replace (verhindert korrupte Config bei Absturz mitten im Schreiben).
        var tmp = configPath + ".tmp";
        using (var fs = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None))
        using (var sw = new StreamWriter(fs, new UTF8Encoding(encoderShouldEmitUTF8Identifier: false)))
        {
            sw.Write(root.ToJsonString(JsonOpts));
        }
        File.Move(tmp, configPath, overwrite: true);
    }

    private static string ResolveConfigPath()
    {
        var jsonc = Path.Combine(ConfigDir, "opencode.jsonc");
        if (File.Exists(jsonc)) return jsonc;

        var json = Path.Combine(ConfigDir, "opencode.json");
        return json;
    }

    private static JsonNode PatchProvider(JsonNode root, string slug, string modelDisplayName, ProviderEntry chosen, IReadOnlyList<ProviderEntry> all, string? thinkingLevel)
    {
        // order enthält bewusst nur den gewählten Provider: Frank will exaktes Routing ohne Fallback.
        var order = new JsonArray { chosen.ProviderSlug };

        var providerBlock = new JsonObject
        {
            ["order"] = order,
            ["allow_fallbacks"] = false,
            ["require_parameters"] = true,
        };
        var optionsBlock = new JsonObject { ["provider"] = providerBlock };
        ClearThinkingOptions(optionsBlock);
        ApplyThinkingOptions(optionsBlock, "openrouter", slug, thinkingLevel);

        // EnsureObject-Ergebnis zurückgeben, NICHT root: ist root ausnahmsweise kein Objekt
        // (korrupte opencode.json als Array/Skalar), liefert EnsureObject ein neues, losgelöstes
        // Objekt — ein "return root" würde die Datei unverändert zurückschreiben und den Patch
        // still verwerfen. Für gültige Objekt-Configs ist rootObject identisch mit root.
        var rootObject = JsonExtensions.EnsureObject(root);
        var models = rootObject.GetOrAddObject("provider").GetOrAddObject("openrouter").GetOrAddObject("models");
        var modelNode = models.GetOrAddObject(slug);
        modelNode["name"] = $"{modelDisplayName} via {chosen.ProviderName}";
        modelNode["options"] = optionsBlock;

        // „Latest“-Aliasse wie ~z-ai/glm-latest:free fehlen im OpenCode-Katalog. Ohne Kontextgrenze rechnet
        // OpenCode mit 0 und komprimiert nie, deshalb die Werte des gewählten Anbieters mitgeben.
        if (slug.StartsWith('~') && chosen.ContextLength > 0)
        {
            var limit = modelNode.GetOrAddObject("limit");
            limit["context"] = chosen.ContextLength;
            limit["output"] = chosen.MaxCompletionTokens is > 0 and var maxOutput
                ? maxOutput
                : Math.Min(chosen.ContextLength, 32_000);
        }

        return rootObject;
    }

    /// <summary>
    /// Traegt den LM-Studio-Provider (OpenAI-kompatibel, lokal) samt gewaehltem Modell in die
    /// globale opencode-Konfig ein. Bestehende Eintraege bleiben erhalten, es wird nur ergaenzt.
    /// </summary>
    /// <summary>Kontextlaenge, mit der ein noch nicht geladenes LM-Studio-Modell geladen wird.</summary>
    private const int DefaultLmStudioContext = LmStudioService.PreferredContext;

    private static JsonNode PatchLmStudioModel(JsonNode root, string slug, string modelDisplayName)
    {
        var rootObject = JsonExtensions.EnsureObject(root);
        var provider = rootObject.GetOrAddObject("provider").GetOrAddObject(LmStudioService.ProviderId);
        provider["npm"] = "@ai-sdk/openai-compatible";
        provider["name"] = "LM Studio (lokal)";

        var options = provider.GetOrAddObject("options");
        options["baseURL"] = LmStudioService.BaseUrl;
        // LM Studio prueft keinen Schluessel, das SDK verlangt aber einen nicht-leeren Wert.
        options["apiKey"] = "lm-studio";

        var modelNode = provider.GetOrAddObject("models").GetOrAddObject(slug);
        modelNode["name"] = modelDisplayName;
        modelNode["tool_call"] = true;

        // Das Kontextfenster MUSS der Ladeeinstellung in LM Studio entsprechen. Steht hier eine
        // kleinere Zahl, hält OpenCode den Kontext für fast voll, startet sofort die
        // Auto-Komprimierung und komprimiert danach immer wieder das Komprimierte.
        //
        // Ist das Modell bereits geladen, gilt sein tatsächlicher Wert — auch ein kleiner. Er wird
        // bewusst nicht auf ein Minimum angehoben: die Ladeeinstellung in LM Studio gehört dem
        // Benutzer, und eine geschönte Zahl in der Konfig würde OpenCode gegen ein Fenster rechnen
        // lassen, das es gar nicht gibt. Ist das Modell noch nicht geladen, gilt vorläufig der Wert,
        // mit dem das Startskript lädt — es korrigiert den Eintrag danach auf den echten Wert.
        var loadedContext = LmStudioService.GetLoadedContextLength(slug);
        var context = loadedContext > 0 ? loadedContext : DefaultLmStudioContext;
        var limit = modelNode.GetOrAddObject("limit");
        limit["context"] = context;
        limit["output"] = LmStudioService.OutputLimitFor(context);
        return rootObject;
    }

    private static JsonNode PatchDirectModel(JsonNode root, string providerId, string slug, string modelDisplayName, string? thinkingLevel)
    {
        // Siehe PatchProvider: EnsureObject-Ergebnis verwenden und zurückgeben, damit der Patch
        // auch bei einer nicht-objektförmigen Wurzel greift statt still verloren zu gehen.
        var rootObject = JsonExtensions.EnsureObject(root);
        var providerNode = rootObject.GetOrAddObject("provider").GetOrAddObject(providerId);
        // Eine vorhandene Whitelist blendet alle nicht genannten Modelle aus; OpenCode meldet das
        // gewählte Modell dann als "not valid" und fällt auf ein anderes zurück (GPT-6.1 Terra).
        if (providerNode["whitelist"] is JsonArray whitelist &&
            !whitelist.Any(n => string.Equals(n?.GetValue<string>(), slug, StringComparison.OrdinalIgnoreCase)))
            whitelist.Add(slug);
        var models = providerNode.GetOrAddObject("models");
        var modelNode = models.GetOrAddObject(slug);
        modelNode["name"] = modelDisplayName;

        var optionsBlock = modelNode.GetOrAddObject("options");
        // OpenCode variants own the active reasoning level. Keeping reasoningEffort in model
        // options pins every request and prevents in-session variant changes from taking effect.
        ClearThinkingOptions(optionsBlock);
        if (UsesPriorityServiceTier(providerId, slug)) NormalizeExistingOpenAIModels(models);
        return rootObject;
    }

    private static bool RemoveLegacyGpt56Overrides(JsonNode root)
    {
        if (root is not JsonObject rootObject ||
            rootObject["provider"] is not JsonObject providers ||
            providers["openai"] is not JsonObject openAi ||
            openAi["models"] is not JsonObject models)
            return false;

        var changed = false;
        foreach (var slug in new[]
        {
            Gpt56SolSlug, Gpt56SolFastSlug,
            Gpt56TerraFastSlug,
            Gpt56LunaSlug, Gpt56LunaFastSlug,
            // GPT-6.3 Astra ersetzt 6.2 Astra (Frank, 11.12.2026).
            "gpt-6.2-astra"
        })
        {
            changed |= models.Remove(slug);
        }

        return changed;
    }

    private static void NormalizeExistingOpenAIModels(JsonObject models)
    {
        NormalizeModelPair(models, Gpt55Slug, Gpt55FastSlug, "GPT-5.5");
    }

    private static void NormalizeModelPair(JsonObject models, string normalSlug, string fastSlug, string displayName)
    {
        if (models[normalSlug] is JsonObject normal)
        {
            normal["name"] = displayName;
            normal.Remove("id");
            var normalOptions = normal.GetOrAddObject("options");
            normalOptions.Remove("serviceTier");
            ClearThinkingOptions(normalOptions);
        }

        if (models[fastSlug] is JsonObject fast)
        {
            fast["id"] = normalSlug;
            fast["name"] = $"{displayName} Fast";
            var fastOptions = fast.GetOrAddObject("options");
            ClearThinkingOptions(fastOptions);
            fastOptions["serviceTier"] = "priority";
        }
    }

    private static bool UsesPriorityServiceTier(string providerId, string slug)
    {
        if (!string.Equals(providerId, "openai", StringComparison.OrdinalIgnoreCase)) return false;

        var modelId = slug.Trim();
        if (modelId.StartsWith("openai/", StringComparison.OrdinalIgnoreCase)) modelId = modelId["openai/".Length..];
        return string.Equals(modelId, Gpt56SolFastSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56TerraFastSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56LunaFastSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt55FastSlug, StringComparison.OrdinalIgnoreCase);
    }

    private static bool IsGpt56Model(string providerId, string slug)
    {
        if (!string.Equals(providerId, "openai", StringComparison.OrdinalIgnoreCase)) return false;

        var modelId = slug.Trim();
        if (modelId.StartsWith("openai/", StringComparison.OrdinalIgnoreCase)) modelId = modelId["openai/".Length..];
        return string.Equals(modelId, Gpt56SolSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56SolFastSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56TerraSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56TerraFastSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56LunaSlug, StringComparison.OrdinalIgnoreCase) ||
               string.Equals(modelId, Gpt56LunaFastSlug, StringComparison.OrdinalIgnoreCase);
    }

    private static void ApplyThinkingOptions(JsonObject optionsBlock, string providerId, string slug, string? thinkingLevel)
    {
        thinkingLevel = NormalizeThinkingLevel(thinkingLevel);
        if (string.IsNullOrWhiteSpace(thinkingLevel)) return;

        var id = slug.Trim().ToLowerInvariant();
        if (string.Equals(providerId, "openai", StringComparison.OrdinalIgnoreCase)
            || id.StartsWith("openai/", StringComparison.Ordinal)
            || id.Contains("gpt", StringComparison.Ordinal))
        {
            optionsBlock["reasoningEffort"] = thinkingLevel;
            return;
        }

        optionsBlock["reasoning"] = new JsonObject { ["effort"] = thinkingLevel };
    }

    private static void ClearThinkingOptions(JsonObject optionsBlock)
    {
        optionsBlock.Remove("reasoningEffort");
        optionsBlock.Remove("reasoningSummary");
        optionsBlock.Remove("reasoning");
        optionsBlock.Remove("thinking");
        optionsBlock.Remove("effort");
    }
}

internal sealed record TerminalTabColor(string Name, string Hex);

internal sealed record PowerShellExecutable(string Path, bool IsPwsh);

internal sealed class TabColorState
{
    public string? LastColor { get; set; }
    public List<string> Remaining { get; set; } = [];
}

internal static class JsonExtensions
{
    public static JsonObject GetOrAddObject(this JsonObject obj, string name)
    {
        if (obj.TryGetPropertyValue(name, out var n) && n is JsonObject o) return o;
        var created = new JsonObject();
        obj[name] = created;
        return created;
    }

    public static JsonObject EnsureObject(this JsonNode? node)
    {
        if (node is JsonObject o) return o;
        return new JsonObject();
    }

    public static JsonObject GetOrAddObject(this JsonNode? node, string name) => node.EnsureObject().GetOrAddObject(name);
}
