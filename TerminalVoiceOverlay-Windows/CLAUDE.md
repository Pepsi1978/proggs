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
| `Services/GeminiTranscribeClient.cs` | Gemini Live API (WebSocket) speech-to-text — `gemini-3.5-transcribe-live` only supports `bidiGenerateContent`. VAD MUST be disabled (`automaticActivityDetection.disabled` + manual `activityStart`/`activityEnd`), else it cuts off at the first pause. Language and vocabulary go into `inputAudioTranscription.languageCodes` (array!) / `.customVocabulary` — `speechConfig` does not exist on this model |
| `Services/GeminiBatchTranscribeClient.cs` | **Default Gemini path.** `gemini-3.5-transcribe` via the Interactions API (`POST /v1beta/interactions`), audio inline as base64 — no WebSocket, no VAD, no file upload. Measured 4,4 s vs 15,1 s for the live variant; WER 2,6 % vs 4,0 % (Groq 4,6 %). Mode `verbatim`, because `smart` drops words |
| `Services/PersonalVocabulary.cs` | Shared word list from `SK/VoiceOverlays/personal-vocabulary.txt`, fed to both Gemini paths as `customVocabulary` |
| `Services/ParakeetVocabularySetting.cs` | Dictionary for offline speech-to-text, separate from the Gemini one: switch `SK/VoiceOverlays/parakeet-vocabulary-enabled.txt` (missing = on), terms `SK/VoiceOverlays/parakeet-vocabulary.txt` (missing = starter list), shared by TVO/CVO, in the Drive bundle. Passed per recording as sherpa-onnx hotwords (`A/B/C`) via own P/Invoke in `ParakeetLocalClient` (the NuGet binding has no such stream); `bpe.vocab` is linked in the csproj from `../Jarvis/app/src/main/assets/parakeet/` and lands next to the .exe |
| `Services/SpeechToTextRouter.cs` | Picks Groq / Gemini / Gemini-Live per recording; falls back to Groq on any technical Gemini failure (quota, network) but NOT on `NoSpeechException`; Whisper hallucination guard stays Groq-only |
| `Services/TranscriptionEngineSetting.cs` | Engine switch (`groq` / `gemini` / `gemini-live` / `parakeet`), stored as `SK/VoiceOverlays/transcription-engine.txt` |
| `Services/ParakeetLocalClient.cs` | **Offline speech-to-text** (`parakeet`): parakeet-primeline via NuGet `org.k2fsa.sherpa.onnx`, CPU, 4 threads. Model (~640 MB, pinned revision of `flozen1981/parakeet-primeline-onnx`, same as winidi/dictate) in `%LOCALAPPDATA%\VoiceOverlays\`, shared by TVO/CVO, downloaded from Settings. Never falls back to Groq/Gemini |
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
  and GEMINI_TRANSCRIBE_API_KEY / GEMINI_TRANSCRIBE_MODEL (optional, Gemini speech-to-text)
