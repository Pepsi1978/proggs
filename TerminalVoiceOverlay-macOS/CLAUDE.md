# TerminalVoiceOverlay-macOS

Voice-to-text overlay for terminal applications (iTerm, Terminal.app, Warp) on macOS.
Press a hotkey → speak → text is typed into the active terminal.

## Build

**Always use `build.sh`** — never compile with `swiftc` directly.
`build.sh` handles certificate signing with "Frank Local Dev", which preserves TCC (accessibility) permissions across rebuilds.

```bash
bash build.sh
open build/TerminalVoiceOverlay.app
```

Direct `swiftc` results in ad-hoc signing → macOS revokes accessibility permissions on every rebuild.

## Architecture

| File | Purpose |
|------|---------|
| `Config.swift` | API keys from .env, configuration |
| `AudioRecorder.swift` | AVAudioEngine microphone recording |
| `GroqWhisperClient.swift` | Groq Whisper API for speech-to-text |
| `GeminiBatchTranscribeClient.swift` | Gemini speech-to-text via the Interactions API (`POST /v1beta/interactions`), audio inline as base64. Models `gemini-transcribe-1` (default) and `gemini-3.5-transcribe`; model names in `.env` are ignored. Fallback chain per recording: chosen model with both keys (second key only on 429/401/403 or a 400 "API key"), then the other model (also after an HTTP 200 with an error, a status other than `completed` or an unknown structure), then Groq; network loss or an exhausted time budget (30 s + 5 s per audio minute, whole chain, duration from the WAV header) goes straight to Groq. Recordings over 60 s on Transcribe 1 MUST send `mode.timestamp_granularities: ["word"]` (only valid with `verbatim`), else text around long pauses vanishes silently. Every request sends `store: false`, else Google keeps audio and text for up to 55 days |
| `GeminiKeyOrderSetting.swift` | Which Gemini key goes first: `free` (`GEMINI_TRANSCRIBE_API_KEY`, default) or `paid` (key from the settings window, read per recording, else `GEMINI_API_KEY`), stored as `SK/VoiceOverlays/gemini-key-order.txt` |
| `PersonalVocabulary.swift` | Shared word list from `SK/VoiceOverlays/personal-vocabulary.txt`, fed to Gemini as `customVocabulary` |
| `ParakeetVocabularySetting.swift` | Dictionary for offline speech-to-text, separate from the Gemini one: switch `SK/VoiceOverlays/parakeet-vocabulary-enabled.txt` (missing = on), terms `SK/VoiceOverlays/parakeet-vocabulary.txt` (missing = starter list), shared by TVO/CVO, in the Drive bundle. Passed per recording as sherpa-onnx hotwords (`A/B/C`); `bpe.vocab` comes from `../Jarvis/app/src/main/assets/parakeet/` via `build.sh` into `Contents/Resources` |
| `SpeechToTextRouter.swift` | Picks Groq / Gemini / Parakeet per recording; Groq is the last step for any Gemini failure and also when Gemini finds no speech (Groq's local pre-filter rejects real silence before sending and returns an empty success, so nothing is typed) |
| `TranscriptionEngineSetting.swift` | Engine switch (`groq` / `gemini` = Transcribe 1 / `gemini-3.5` / `parakeet`), stored as `SK/VoiceOverlays/transcription-engine.txt`. `choices` is the single list behind the popups of both settings windows (`PBSettingsDialog`, `SettingsDialog`) |
| `ParakeetLocalClient.swift` | **Offline speech-to-text** (`parakeet`): parakeet-primeline (German fine-tune of Parakeet TDT 0.6B v3, int8) via sherpa-onnx C API, CPU, 4 threads. Model (~640 MB, pinned revision of `flozen1981/parakeet-primeline-onnx`, same as winidi/dictate) in `~/Library/Application Support/VoiceOverlays/`, shared by TVO/CVO, downloaded from Settings. Never falls back to Groq/Gemini. dylibs come from `../voice-overlay-sherpa.sh` (cache `~/Library/Caches/sherpa-onnx`) into `Contents/Frameworks` |
| `build.sh` | **Fixed source list** — every new `.swift` file must be added there, otherwise it is silently not compiled |
| `GeminiClient.swift` | Gemini API for text correction/formatting |
| `TerminalController.swift` | CGEvent keyboard simulation for terminals (Ctrl+U to clear line) |
| `AppWatcher.swift` | NSWorkspace observer for target app detection |
| `OverlayPanel.swift` | Floating NSPanel overlay UI |
| `ErrorDescriptions.swift` | Extracted error description methods |
| `AppDelegate.swift` | App lifecycle, hotkey registration, orchestration |
| `main.swift` | Entry point |

## Key Patterns

- **Text insertion**: CGEvent keyboard simulation with clipboard save/restore
- **Line clearing**: Ctrl+U (terminal-specific)
- **Target apps**: iTerm2, Terminal.app, Warp (bundle IDs in AppWatcher.swift)
- **Thread safety**: DispatchQueue.main.async for all UI updates
- **Retries**: DispatchQueue.asyncAfter (never Thread.sleep on main thread)
- **Code signing**: "Frank Local Dev" certificate (not ad-hoc)

## Sister Project (CRITICAL)

**ClaudeCodexVoiceOverlay-macOS** shares ~80% of the code.
When changing ANY shared file, ALWAYS apply the same change to:
`~/proggs/ClaudeCodexVoiceOverlay-macOS/`

### Shared files (nearly identical):
Config.swift, AudioRecorder.swift, GroqWhisperClient.swift, GeminiClient.swift,
AppDelegate.swift, AppWatcher.swift, OverlayPanel.swift, ErrorDescriptions.swift, build.sh

### Different files:
- `TerminalController.swift` (this project) vs `InputController.swift` (ClaudeCodex)
- Target apps: terminals vs Electron apps (Claude Desktop, Codex)
- Key combo: Ctrl+U (clear line) vs Cmd+A+Backspace (select all + delete)

## Windows Counterpart

**TerminalVoiceOverlay-Windows** — same functionality in C#/WPF.

| macOS (Swift) | Windows (C#) |
|---------------|-------------|
| TerminalController.swift | Services/TerminalController.cs |
| AppWatcher.swift | Services/TerminalWatcher.cs |
| AudioRecorder.swift | Services/AudioRecorder.cs |
| GroqWhisperClient.swift | Services/GroqWhisperClient.cs |
| GeminiClient.swift | Services/GeminiClient.cs |
| Config.swift | Services/Config.cs |
| OverlayPanel.swift | Views/OverlayWindow.xaml + .cs |
| AppDelegate.swift | App.xaml.cs |
| CGEvent | keybd_event / SendInput (Win32.cs) |
| AVAudioEngine | NAudio |
| NSWorkspace | SetWinEventHook |

## Requirements

- macOS 13.0+, Apple Silicon (arm64)
- Xcode Command Line Tools (`xcode-select --install`)
- .env file with GROQ_API_KEY (required), GEMINI_API_KEY (optional, text correction)
  and GEMINI_TRANSCRIBE_API_KEY (optional, free-tier key for Gemini speech-to-text)
- Accessibility permission in System Settings → Privacy & Security
