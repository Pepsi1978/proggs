# TerminalVoiceOverlay-Windows

Voice-to-text overlay for terminal applications (Windows Terminal, PowerShell, CMD) on Windows.
Press a hotkey → speak → text is typed into the active terminal.

## Build

### Development
```powershell
dotnet build
dotnet run
```

### Release (single .exe)
**Never run `publish.ps1`, `update.ps1` or `dotnet publish -o publish` directly** — they refuse to
build over an existing `publish\*.exe` without the approval marker that only `rebuild-overlay.ps1` sets
after Frank clicks Yes. The only update path:
```powershell
pwsh -File ~/proggs/rebuild-overlay.ps1 TVO
```
Creates a self-contained `TerminalVoiceOverlay.exe` in `./publish/`.
Place a `.env` file next to the .exe with your API keys.

### Auto-Rebuild after commit (CRITICAL)

After EVERY committed + pushed code change to this overlay, Claude Code runs the
rebuild+deploy ITSELF, automatically (Frank never starts it manually):

```powershell
pwsh -File ~/proggs/rebuild-overlay.ps1 TVO
```

This kills watcher + exe (by process NAME), builds `publish`, restarts via `watcher.vbs`,
and verifies the process count. Order: edit -> version bump -> commit -> push ->
**rebuild-overlay.ps1** -> status. If the change touches a file SHARED with
ClaudeVoiceOverlay, use `Both` instead of `TVO`.

**Confirmation dialog:** the script first shows Frank a Yes/No window (like
`update-launcher.ps1`). Nothing is killed or built before he clicks Yes. Start it with the
HIGHEST allowed timeout (600000 ms) and never abort it while the window waits. Output
`OVERLAY_UPDATE_STATUS=cancelled` (No) or `=no-answer` (4 min without click) → do NOT retry,
report to Frank. Never pass `-Force` unless Frank explicitly says so.
A preflight runs before the window and again after the click. `OVERLAY_UPDATE_STATUS=refused` means
it rejected the project (contradictory versions, project not evaluable): no window, nothing killed,
nothing built. Fix the csproj, do not retry unchanged. Bump only `<Version>`; `InformationalVersion`
and its timestamp derive from it at build time.
(Source: memory `feedback_overlay_auto_rebuild_after_commit`.)

## Architecture

| File | Purpose |
|------|---------|
| `Services/Config.cs` | API keys from .env, configuration |
| `Services/AudioRecorder.cs` | NAudio microphone recording |
| `Services/GroqWhisperClient.cs` | Groq Whisper API for speech-to-text |
| `Services/GeminiClient.cs` | Gemini API for text correction/formatting |
| `Services/GeminiBatchTranscribeClient.cs` | Gemini speech-to-text via the Interactions API (`POST /v1beta/interactions`), audio inline as base64. Models `gemini-transcribe-1` (default) and `gemini-3.5-transcribe`. Fallback chain per recording: chosen model with both keys (second key only on 429/401/403), then the other model, then Groq. Recordings over 60 s on Transcribe 1 MUST send `mode.timestamp_granularities: ["word"]` (only valid with `verbatim`), else text around long pauses vanishes silently |
| `Services/GeminiKeyOrderSetting.cs` | Which Gemini key goes first: `free` (`GEMINI_TRANSCRIBE_API_KEY`, default) or `paid` (`GEMINI_API_KEY`), stored as `SK/VoiceOverlays/gemini-key-order.txt` |
| `Services/PersonalVocabulary.cs` | Shared word list from `SK/VoiceOverlays/personal-vocabulary.txt`, fed to both Gemini paths as `customVocabulary` |
| `Services/ParakeetVocabularySetting.cs` | Dictionary for offline speech-to-text, separate from the Gemini one: switch `SK/VoiceOverlays/parakeet-vocabulary-enabled.txt` (missing = on), terms `SK/VoiceOverlays/parakeet-vocabulary.txt` (missing = starter list), shared by TVO/CVO, in the Drive bundle. Passed per recording as sherpa-onnx hotwords (`A/B/C`) via own P/Invoke in `ParakeetLocalClient` (the NuGet binding has no such stream); `bpe.vocab` is linked in the csproj from `../Jarvis/app/src/main/assets/parakeet/` and lands next to the .exe |
| `Services/SpeechToTextRouter.cs` | Picks Groq / Gemini / Parakeet per recording; Groq is the last step for any Gemini failure and also when Gemini finds no speech (Groq's local pre-filter rejects real silence before sending); Whisper hallucination guard stays Groq-only |
| `Services/TranscriptionEngineSetting.cs` | Engine switch (`groq` / `gemini` = Transcribe 1 / `gemini-3.5` / `parakeet`), stored as `SK/VoiceOverlays/transcription-engine.txt` |
| `Services/ParakeetLocalClient.cs` | **Offline speech-to-text** (`parakeet`): parakeet-primeline via NuGet `org.k2fsa.sherpa.onnx`, CPU, 4 threads. Model (~640 MB, pinned revision of `flozen1981/parakeet-primeline-onnx`, same as winidi/dictate) in `%LOCALAPPDATA%\VoiceOverlays\`, shared by TVO/CVO, downloaded from Settings. Never falls back to Groq/Gemini |
| `Services/CodexAccount.cs` | ChatGPT/Codex login (device code), live model list and text requests via `chatgpt.com/backend-api/codex`. Own token, DPAPI-encrypted in `%LOCALAPPDATA%\VoiceOverlays\tvo-codex-auth.dpapi`; never share it with Jarvis/OpenLauncher/Codex CLI (refresh token rotates). New models need a current `CodexVersion` |
| `Services/GermanRewrite.cs` | Checkbox "Eingesprochenen Text in gutes Deutsch umwandeln": rewrites every dictation before pasting, replaces the Gemini correction. Settings in `SK/VoiceOverlays/german-rewrite.json`. On failure the previous path runs (Gemini or raw text) plus a tray hint. UI: `Views/SettingsDialog.Codex.cs` |
| `Services/ProjectKnowledge.cs` | Project context for `GermanRewrite`: the chosen folder (a `~/proggs` subfolder or an own folder such as `E:\SchwedischerSee`) is read in two model calls (overview, then files the model picked) and condensed to a digest in `%LOCALAPPDATA%\VoiceOverlays\projektwissen\`. The digest plus the last dictations go along with every rewrite. Re-read in the background at most hourly when the project changed; a dictation never waits. Only tracked/text files, secret-looking names and strings are left out |
| `Services/TerminalController.cs` | Win32 keyboard simulation for terminals (keybd_event) |
| `Services/TerminalWatcher.cs` | SetWinEventHook for target app detection |
| `Views/OverlayWindow.xaml` | WPF overlay UI (XAML layout) |
| `Views/OverlayWindow.xaml.cs` | WPF overlay code-behind |
| `Models/RecordingState.cs` | Recording state enum |
| `NativeMethods/Win32.cs` | P/Invoke declarations for Win32 APIs |
| `App.xaml.cs` | App lifecycle, hotkey registration, orchestration |
| `app.manifest` | UAC and DPI settings |

## Key Patterns

- **Text insertion**: Clipboard + Ctrl+V via keybd_event/SendInput with clipboard save/restore
- **Line clearing**: Home + Shift+End + Delete (terminal-specific)
- **Target apps**: Windows Terminal, PowerShell, CMD (window class/title matching in TerminalWatcher.cs)
- **Thread safety**: async/await with Dispatcher.Invoke for UI thread
- **Retries**: Task.Delay (never Thread.Sleep on UI thread)
- **Clipboard restore**: Save clipboard before paste, restore after 1500ms Task.Delay (only if the clipboard still holds our text)

## Sister Project (CRITICAL)

**ClaudeVoiceOverlay-Windows** shares ~80% of the code.
**CVO was retired on 11.12.2026** (Frank only uses TVO; autostart removed, not built anymore):
do NOT mirror changes into `ClaudeVoiceOverlay-Windows/` anymore. The notes below are history.

### Shared files (nearly identical):
Config.cs, AudioRecorder.cs, GroqWhisperClient.cs, GeminiClient.cs,
App.xaml.cs, Views/, Models/, NativeMethods/

### Different files:
- `TerminalController.cs` (this project) vs `AppController.cs` (Claude)
- `TerminalWatcher.cs` (this project) vs `AppWatcher.cs` (Claude)
- Target apps: terminals vs Electron apps
- Key combos: Home+Shift+End+Del vs Ctrl+A+Backspace

## macOS Counterpart

**TerminalVoiceOverlay-macOS** — same functionality in Swift/AppKit.

| Windows (C#) | macOS (Swift) |
|-------------|---------------|
| Services/TerminalController.cs | TerminalController.swift |
| Services/TerminalWatcher.cs | AppWatcher.swift |
| Services/AudioRecorder.cs | AudioRecorder.swift |
| Services/GroqWhisperClient.cs | GroqWhisperClient.swift |
| Services/GeminiClient.cs | GeminiClient.swift |
| Services/Config.cs | Config.swift |
| Views/OverlayWindow.xaml + .cs | OverlayPanel.swift |
| App.xaml.cs | AppDelegate.swift |
| NativeMethods/Win32.cs | CGEvent (framework) |
| NAudio | AVAudioEngine (framework) |
| SetWinEventHook | NSWorkspace notifications |

### Porting changes from macOS to Windows:
1. Check which macOS file was changed → find the Windows equivalent in the table above
2. Swift patterns → C# equivalents:
   - `DispatchQueue.main.async { }` → `Dispatcher.Invoke(() => { })`
   - `DispatchQueue.asyncAfter(deadline:)` → `Task.Delay().ContinueWith()`
   - `guard let x = optional else { return }` → `if (x == null) return;`
   - `NSPasteboard.general` → `System.Windows.Clipboard`
   - `CGEvent` → `keybd_event` / `SendInput`
3. Build and test: `dotnet build && dotnet run`

## Requirements

- Windows 10/11, x64
- .NET 10.0 SDK (`dotnet --version`)
- NAudio NuGet package (restored automatically)
- .env file with GROQ_API_KEY (required), GEMINI_API_KEY (optional, text correction)
  and GEMINI_TRANSCRIBE_API_KEY (optional, free-tier key for Gemini speech-to-text)
