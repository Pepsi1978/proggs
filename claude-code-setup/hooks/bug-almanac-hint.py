#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""bug-almanac-hint.py — UserPromptSubmit-Logik des semantischen Almanach-Triggers (Welle 3, 2026-06-15).

Ergaenzt den DATEI-Trigger (bug-almanac-guard, PreToolUse) um einen PROMPT-Trigger: scannt den
User-Prompt auf bereichstypische Stichwoerter und injiziert EINMALIG pro Bereich+Session einen
PASSIVEN Hinweis (additionalContext), welcher Almanach relevant sein koennte. So wird auch reine
Konzept-/Planungs-Arbeit OHNE Datei-Edit abgedeckt (der Datei-Guard greift erst beim Edit).

Bewusst KEINE Embeddings/MCP (in einem Hook nicht sauber aufrufbar) — robuste Mehrwort-Stichwort-
Heuristik. Passiv: nie Block, nur Hinweis. Einmalig je Bereich/Session (Marker im TEMP), damit
UserPromptSubmit-additionalContext nicht akkumuliert (claude-hooks 2.5). Gibt bei Treffer EIN
spec-konformes JSON aus, sonst nichts. Endet immer mit 0.

Aufgerufen von bug-almanac-hint.{ps1,sh} (duenne Wrapper: stdin rein, stdout durch).
"""
import sys
import os
import re
import json
import hashlib
import tempfile

# almanach-relpath -> (Anzeigename, [Mehrwort-/eindeutige Stichwoerter, lowercase])
AREAS = {
    "peripherie/govee": ("Govee-Lampen ohne App (BLE V1, LAN, Cloud)", ["govee", "schlafzimmerlampe", "h6022", "table lamp 2", "table-lamp-2", "makinglifesmarte"]),
    "peripherie/switchbot": ("SwitchBot Cloud-API und Bluetooth", ["switchbot", "switch bot", "switch-bot", "meter pro", "meter-pro", "co2-monitor", "co2 monitor", "hub mini", "hub-mini"]),
    "peripherie/delonghi-coffeelink": ("De'Longhi Coffee Link (Kaffeemaschine)", ["kaffeemaschine", "kaffee maschine", "kaffee-maschine", "delonghi", "de'longhi", "de longhi", "de-longhi", "coffee link", "coffee-link", "coffeelink", "primadonna", "prima donna", "prima-donna", "long black", "long-black", "ecam", "aylanetworks", "ayla cloud", "ayla-cloud"]),
    "peripherie/3d-drucker": ("3D-Drucker (FDM) für die Wohnung", ["3d-drucker", "3d drucker", "3d-druck", "3d druck", "bambu lab", "bambu-lab", "bambulab", "prusa", "core one", "core-one", "qidi", "creality", "tpu 85a", "tpu-85a", "tpu 95a", "tpu-95a", "asa-filament", "asa filament"]),
    "peripherie/huawei-watchface": ("Huawei-Zifferblätter (.hwt)", ["huawei watch", "huawei-watch", "zifferblatt", "watchface", "watch face", "watch-face", ".hwt", "theme studio", "theme-studio"]),
    "opencode/opencode-cli":        ("OpenCode CLI: Modellpreise", ["opencode preise", "opencode-preise", "tui preise", "tui-preise", "tui preis", "tui-preis", "token-cost-sidebar", "gpt-6.1-sol", "gpt 6.1 sol", "gpt-6.2-sol", "gpt 6.2 sol"]),
    "web/chrome-extensions":        ("Chrome-Erweiterungen", ["manifest v3", "manifest_version", "chrome extension", "chrome-erweiterung", "content script", "service worker", "chrome.storage", "chrome.runtime"]),
    "desktop/wake-word":            ("Wake-Word",            ["wake word", "wakeword", "wake-word", "keyword spotter", "sherpa-onnx", "porcupine"]),
    "desktop/groq-transkription":   ("Groq-Transkription",   ["groq whisper", "groq-whisper", "whisper-large-v3", "whisper large v3", "whisper turbo", "whisper-turbo", "groq transkription", "groq-transkription"]),
    "desktop/voice-pipeline":       ("Voice-Pipeline",      ["voice pipeline", "endpointing", "barge-in", "wachfenster", "vad-"]),
    "desktop/laptop-helligkeit-asus-nvidia": ("Laptop-Helligkeit (ASUS/NVIDIA)", ["display helligkeit", "display-helligkeit", "displayhelligkeit", "bildschirm helligkeit", "bildschirm-helligkeit", "bildschirmhelligkeit", "helligkeitsregelung", "helligkeitsregler", "helligkeitstasten", "helligkeits-tasten", "wmimonitorbrightness", "g834jz", "laptop backlight", "laptop-backlight"]),
    "android/jetpack-compose":      ("Jetpack Compose",      ["jetpack compose", "recomposition", "@composable", "compose state", "remembersaveable"]),
    "android/app-widgets":          ("App-Widgets",          ["app widget", "app-widget", "appwidget", "homescreen widget", "homescreen-widget", "startbildschirm widget", "startbildschirm-widget", "listen widget", "listen-widget", "remoteviews", "remote views", "remote-views", "remotecollectionitems", "glance widget", "glance-widget", "appwidgetprovider"]),
    "android/room":                 ("Room-DB",              ["room database", "room dao", "room entity", "@dao", "@entity", "roomdatabase"]),
    "android-build/r8":             ("R8/ProGuard",          ["proguard", "keep rule", "r8 minify", "minifyenabled", "shrinkresources"]),
    "android/firebase-billing":     ("Firebase Billing",     ["firebase billing", "play billing", "in-app purchase", "paywall", "billingclient"]),
    "claude-tooling/claude-code-cloud": ("Claude Code Cloud", ["cloud-sitzung", "cloud sitzung", "cloud-session", "cloud session", "claude code on the web", "claude.ai/code", "claude_code_remote", "apk-update-cloud", "apk update cloud", "setup-skript", "setup skript", "cloud-umgebung", "cloud umgebung", "remote control", "remote-control", "teleport", "routine-fire", "routine fire", "api-trigger", "api trigger", "claude-code-routine", "claude code routine"]),
    "claude-tooling/claude-hooks":  ("Claude Hooks",         ["posttooluse", "pretooluse", "sessionstart hook", "claude hook", "hookspecificoutput", "askuserquestion", "updatedinput", "stop-hook", "stop hook", "posttoolusefailure"]),
    "web/typescript":               ("TypeScript",           ["tsconfig", "moduleresolution", "ts-node", "strictnullchecks"]),
    "web/terminal-farbschemata":    ("Terminal-Farbschemata", ["xterm.js", "xterm theme", "xterm-theme", "farbschema", "farbschemata", "terminal theme", "terminal-theme", "hellmodus", "dunkelmodus", "light theme", "light-theme", "dark theme", "dark-theme", "mincontrast", "minimumcontrastratio", "light-ansi", "dark-ansi"]),
    "android/retrofit-okhttp-moshi":("Retrofit/OkHttp",      ["retrofit", "okhttp", "moshi", "interceptor"]),
    "server/docker":                ("Docker/Compose",       ["docker compose", "docker-compose", "compose.yaml", "compose.yml", "dockerfile", "depends_on", "mem_limit", "healthcheck", "restart: unless-stopped", "ufw docker", "named volume", "json-file log"]),
    "server/reverse-proxy-tls":     ("Reverse-Proxy/TLS (Caddy)", ["caddy", "caddyfile", "reverse_proxy", "reverse proxy", "lets encrypt", "let's encrypt", "acme", "tls renewal", "on-demand-tls", "flush_interval", "trusted_proxies", "handle_path", "network-online.target", "systemd unit", "journald", "unattended-upgrades", "needrestart", "vm.swappiness", "fail2ban", "ufw allow", "certbot", "ntp drift"]),
    "server/vps-hosting":           ("VPS/Server-Sicherheit", ["hostinger", "vps sicherheit", "vps-sicherheit", "server sicherheit", "server-sicherheit", "sicherheitslücke", "sicherheitsluecke", "sicherheits audit", "sicherheits-audit", "minio", "redis passwort", "redis-passwort", "requirepass", "x11forwarding", "cloud-init", "cloud init", "api key diebstahl", "api-key-diebstahl", "llmjacking"]),
    "server/ai-agent-frameworks":   ("KI-Agent (Loop/Tools)", ["autonomer agent", "agent loop", "tool loop", "tool-loop", "bibliothekar-agent", "dirigent-agent", "pydantic-ai", "pydantic_ai", "langgraph", "create_react_agent", "graphrecursionerror", "max iterations", "tool_use", "tool_result", "idempotency key", "memory poisoning", "exponential backoff", "run_in_threadpool"]),
    "server/fastapi":               ("FastAPI/uvicorn",      ["fastapi", "uvicorn", "async def endpoint", "blockiert den event loop", "event-loop blockiert", "run_in_threadpool", "asyncio.to_thread", "corsmiddleware", "allow_credentials", "@app.exception_handler", "app.add_middleware", "uvicorn --workers", "lifespan event", "on_event startup", "backgroundtasks", "request.body() limit", "pydantic v2 fastapi", "starlette"]),
    "server/chatgpt-plugin-dateien": ("ChatGPT-Plugin: Dateien/Karten", ["chatgpt plugin", "chatgpt-plugin", "apps sdk", "apps-sdk", "mcp apps", "mcp-apps", "outputtemplate", "resourceuri", "ui://", "structuredcontent", "widgetcsp", "widget csp", "widget-csp", "fileparams", "chatgpt widget", "chatgpt-widget", "chatgpt karte", "chatgpt-karte", "in chatgpt anzeigen", "profile=mcp-app", "skybridge", "toolresponsemetadata"]),
    "server/client-anbindung":      ("Client-Anbindung (VPN/REST)", ["network security config", "network_security_config", "cleartext http", "cleartext not permitted", "cleartexttrafficpermitted", "app transport security", "nsallowslocalnetworking", "nslocalnetworkusagedescription", "local network permission", "wireguard client", "always-on vpn", "per-app vpn", "trust anchor for certification", "certificate pinning", "ip im san", "idempotency key", "offline outbox", "10.8.0.1", "brain_url", "doze netzwerk", "dontkillmyapp", "com.apple.security.network.client"]),
    "opencode/server-agent-remote-mcp": ("Remote-MCP/Server-Agent (CLI)", ["remote mcp anbinden", "type remote url", "type: remote", "mcp add --transport", "claude mcp add", "second-brain mcp", "10.8.0.1:8001", "mcp nur ueber wireguard", "mcp ueber vpn", "invalid host header", "allowed_hosts", "no valid session id", "mcp reconnect", "server-only agent", "server-only mode", "mcp tools nur subagent", "mcp tools tauchen nicht auf", "eigenes gehirn anbinden", "zweites gehirn mcp"]),
    "opencode/antigravity-gemini-cli": ("Antigravity CLI (agy) / Gemini CLI mit Google-Abo", ["antigravity cli", "antigravity-cli", "agy.exe", "agy models", "agy --model", "gemini cli", "gemini-cli", "@google/gemini-cli", "gemini 4 argon", "gemini-4-argon", "gemini code assist for individuals", "no longer supported for gemini", "skipping system settings file", "gemini_cli_system_settings_path", "login with google", "login-with-google", "google ai ultra", "google-ai-ultra"]),
    "opencode/kimi-code-gateway":   ("Kimi Code/Kimi for Coding (Abo, Gateway)", ["kimi code", "kimi-code", "kimi for coding", "kimi-for-coding", "kimi k3", "kimi-k3", "k3-256k", "api.kimi.com", "api.kimi.ai", "moonshot", "kimi.ai", "kimi abo", "kimi-abo", "kimi kontingent", "only available for coding agents"]),
    "agents/multi-agent-interop":   ("Multi-Agent-Interop", ["mcp server", "mcp-server", "model context protocol", "model-context-protocol", "a2a", "agent2agent", "agent-to-agent", "agent to agent", "agentenprotokoll", "agenten-protokoll", "acp", "agent client protocol", "agent communication protocol", "handoff", "handoffs", "cross-vendor", "cross vendor", "modelluebergreifend", "modellübergreifend", "agent-uebergabe", "agent übergabe", "git worktree", "git-worktree", "worktree isolation", "agenten-schwarm", "agenten schwarm", "agent swarm", "agent-swarm", "ledger-datei", "ledger datei", "task ledger", "task-ledger", "claude agent sdk", "claude-agent-sdk", "tool poisoning", "tool-poisoning"]),
    "agents/loop-engineering":      ("Loop Engineering",     ["loop engineering", "loop-engineering", "agentic loop", "agentic-loop", "ralph loop", "ralph-loop", "ralph wiggum", "react loop", "react-loop", "reflexion", "self-improving agent", "self-improving loop", "self-improving-loop", "bounded execution", "circuit breaker", "circuit-breaker", "evaluator-optimizer", "reflection loop", "reflection-loop", "loop-agent", "loop agent", "agenten-loop", "agenten loop", "agent in einer schleife", "agent in einer endlosschleife", "schleifen-agent"]),
    "agents/agenten-bauen":         ("KI-Agenten selbst bauen", ["agent bauen", "agenten bauen", "agent-bauen", "agenten-bauen", "ki-agent bauen", "ki agent bauen", "ki-agenten bauen", "ki agenten bauen", "agenten-schleife", "agenten schleife", "agentenschleife", "tool use", "tool-use", "function calling", "function-calling", "tool_result", "tool_use", "stop_reason", "werkzeugaufruf", "werkzeug-aufruf", "koog", "codex sdk", "codex-sdk", "openai agents sdk", "openai-agents-sdk", "sign in with chatgpt", "sign-in-with-chatgpt", "siwc", "lethal trifecta", "lethal-trifecta", "agent evals", "agent-evals", "agenten-evals", "agenten evals"]),
    "apis/tts-provider":            ("TTS/Sprachausgabe",    ["text-to-speech", "text to speech", "texttospeech", "sprachausgabe", "vorlesen", "vorlese-", "vorlesestimme", "tts-engine", "tts engine", "tts-stimme", "tts stimme", "edge-tts", "edge tts", "chirp 3", "chirp3", "neural voice", "neural-voice", "piper-stimme", "piper stimme", "piper tts", "piper-tts", "kokoro", "supertonic", "pocket tts", "pocket-tts", "sherpa-onnx tts", "sherpa onnx tts", "lokales tts", "lokales-tts", "on-device tts", "on-device-tts", "offline tts", "offline-tts", "picovoice orca", "embedded speech", "synthesizetofile"]),
    "apis/stt-provider":            ("STT/Spracherkennung",  ["speech-to-text", "speech to text", "spracherkennung", "stt-anbieter", "stt anbieter", "stt-modell", "stt modell", "stt-vergleich", "stt vergleich", "wortfehlerrate", "word error rate", "gemini-3.5-transcribe", "gemini 3.5 transcribe", "gemini transcribe", "gemini-transcribe", "gpt-transcribe", "gpt transcribe", "deepgram", "assemblyai", "scribe v2", "scribe-v2", "voxtral", "parakeet", "canary-1b", "canary 1b", "transkriptionsanbieter", "transkriptions-anbieter", "diktat-erkennung", "diktat erkennung", "mai-transcribe", "mai transcribe", "fun-asr", "fun asr", "qwen3-asr", "qwen3 asr", "grok voice", "grok-voice", "artificial analysis", "artificial-analysis", "flash-lite transcribe", "flash lite transcribe"]),
    "apis/proscenic-cloud":         ("Proscenic-Cloud (Saugroboter)", ["proscenic", "m7 pro", "m7-pro", "saugroboter", "saug-roboter", "staubsauger-steuerung", "staubsauger steuerung", "proscenichome", "getsockaddr", "depthtotalclean"]),
    "apis/strava-api":              ("Strava API",           ["strava", "athlete/activities", "strava sync", "strava-sync", "application status inactive", "trainings werden nicht synchronisiert", "polar trainings", "polar-trainings"]),
    "apis/suno-mcp":                ("Suno MCP",             ["suno", "suno mcp", "suno-mcp", "api.suno.com", "sunodownload", "suno download", "suno-download", "studio-api-prod", "suno bibliothek", "suno-bibliothek"]),
    "apis/google-gemini-api":       ("Google Gemini API",    ["gemini api", "gemini-api", "generativelanguage", "google-genai", "google genai", "gemini transcribe", "gemini-transcribe", "transcribe-live", "transcribe live", "live api", "live-api", "bidigeneratecontent", "inputaudiotranscription", "interiminputtranscription", "activitystart", "activityend", "automaticactivitydetection", "silencedurationms", "customvocabulary", "custom vocabulary", "speechconfig", "interactions api", "interactions-api", "sprache zu text", "sprache-zu-text", "speech to text", "speech-to-text", "transkription", "transkribieren", "diktat", "thinkingconfig", "gemini embedding", "gemini-embedding", "embeddinggemma", "embedding gemma", "embedding-gemma", "embedding modell", "embedding-modell", "bildsuche", "bild-suche", "fotosuche", "foto-suche", "videosuche", "video-suche", "multimodale suche", "multimodale-suche", "gemini live", "gemini-live", "gemini 3.8", "gemini-3.8", "flash live", "flash-live", "native audio", "native-audio", "sessionresumption", "session resumption", "session-resumption", "goaway", "contextwindowcompression", "extended thinking", "extended-thinking"]),
    "gaming/dlss5-mod-inoffiziell":  ("DLSS 5 Mod inoffiziell", ["dlss 5 mod", "dlss-5-mod", "dlss5 mod", "dlss5-mod", "dlssnr", "nvngx_dlssnr", "dlss5 feeder", "dlss5-feeder", "dlss5 swapper", "dlss5-swapper", "optiscaler dlssnr", "optiscaler-dlssnr", "renodx", "neural rendering", "neural-rendering", "deep fried chicken", "deep-fried-chicken", "reshade"]),
    "gaming/unreal-engine":  ("Unreal Engine 5.8/5.9 (MCP, PCG, Landscape, Fab)", ["bodenplatten", "kachelspeicher", "runtime virtual texture", "runtime-virtual-texture", "unreal engine", "unreal-engine", "unreal editor", "fps im wald", "100 fps", "videospeicher", "video memory", "springende bäume", "springende-bäume", "black alder", "black-alder", "blackalder", "simplewind", "unreal-editor", "unreal mcp", "unreal-mcp", "unreal projekt", "unreal-projekt", "uproject", "megascans", "megaplants", "realityscan", "reality scan", "nanite foliage", "nanite-foliage", "pcg graph", "pcg-graph", "schwedischer see", "schwedischer-see", "spielaufnahme", "sink writer", "sink-writer", "single layer water", "single-layer-water", "lumen spiegelung", "lumen-spiegelung", "opaquebasepass", "wasserflackern", "realismus-runde", "realismus runde"]),
    "gaming/frame-generation-alle-karten":  ("Zwischenbilder NVIDIA, AMD, Intel", ["zwischenbilder", "xess", "fsr", "fsr frame generation", "fsr-frame-generation", "xess-fg", "xess frame generation", "dlssg", "dlss-g", "multi frame generation", "multi-frame-generation", "swapchain"]),
    "gaming/nvidia-dlss-override":  ("NVIDIA DLSS Override", ["dlss", "dlss override", "dlss-override", "profile inspector", "profile-inspector", "nvidia profile inspector", "nvngx", "nvngx_dlss", "dlss swapper", "dlss-swapper", "dlsstweaks", "optiscaler", "smooth motion", "smooth-motion", "frame generation", "frame-generation", "multi frame generation", "dlss 5", "dlss5", "dlss-5", "ricochet"]),
    "gaming/spielkarten-koordinaten":  ("Spielkarten-Koordinaten", ["dmzkarte", "dmz-karte", "hajin", "tac-map", "tacmap", "metaradar", "dmzmap", "interaktive karte", "spielkarte", "map marker", "rasterfeld", "grid kalibrier"]),
    "gaming/netzwerk-latenz-5g-router":  ("Gaming über 5G-Router (Ping/Jitter)", ["paketverlust", "packet loss", "packet-loss", "bufferbloat", "latenzschwankung", "jitter", "hoher ping", "hoher-ping", "ping spitzen", "ping-spitzen", "5g router", "5g-router", "tenda", "5g03", "sinr", "rsrp", "rsrq", "5g sa", "5g-sa", "n28", "n78", "o2 cgnat", "o2-cgnat", "gamingservices", "gaming services", "gaming-services", "advanced shader delivery", "microsoft store fenster", "microsoft-store-fenster", "ax201", "sqm", "cake-autorate", "cake autorate", "nat strikt", "nat-strikt", "funkmast", "funk-mast", "enodeb", "cellmapper", "band lock", "band-lock", "lock band", "lock-band", "5g nsa", "5g-nsa", "mastaustausch", "mast austausch", "standortbescheinigung", "emf karte", "emf-karte", "gnb", "funkturm", "funk-turm"]),
    "android/emulator-foldable":    ("Emulator/Foldable",    ["android emulator", "android-emulator", "emulator starten", "avd", "avd anlegen", "virtuelles geraet", "virtuelles gerät", "foldable", "faltbar", "fold 8", "fold8", "z fold", "aufgeklappt", "zugeklappt", "cover display", "cover-display", "hinge", "scharnier", "posture", "emulator skin", "emulator-skin", "geraeteskin", "scrcpy", "geraet spiegeln", "gerät spiegeln", "device mirroring", "live edit", "compose hot reload", "layout inspector", "originalgroesse emulator", "originalgröße emulator", "system-image", "system image", "sdkmanager", "avdmanager"]),
    "android/voice-assistant-trigger": ("Weckwort/Assistent Android", ["weckwort", "weck-wort", "hey jarvis", "hey-jarvis", "hey claude", "hey-claude", "claude sprachmodus", "claude-sprachmodus", "stimmerkennung", "stimm-erkennung", "stimmprofil", "sprecherverifikation", "sprecher-verifikation", "speaker verification", "speaker-verification", "openwakeword", "open-wakeword", "keywordspotter", "assist geste", "assist-geste", "chatgpt voice", "chatgpt-voice", "mikrofon dienst", "mikrofon-dienst"]),
    "android/handy-use":            ("Handy-Use (Android fernbedienen)", ["handy-use", "handy use", "handyuse", "bedien mein handy", "steuer das handy", "handy steuern", "handy fernsteuern", "handy-fernsteuerung", "uiautomator", "ui automator", "ui-automator", "adb shell input", "input tap", "screencap", "app_process", "uiautomation"]),
    "android/adb-wlan-debugging":   ("adb über WLAN",       ["adb wlan", "adb-wlan", "adb über wlan", "adb ueber wlan", "wlan debugging", "wlan-debugging", "debugging über wlan", "debugging ueber wlan", "wireless debugging", "wireless-debugging", "adb wifi", "adb-wifi", "adb tcpip", "adb connect", "adb pair", "adb mdns", "wlan installation", "wlan-installation", "adb_wifi_enabled", "per wlan installieren"]),
    "apis/openai-live-realtime":   ("OpenAI Live/Realtime-Sprach-API", ["openai live", "openai-live", "gpt live", "gpt-live", "gpt-live-1", "live/sessions", "gpt realtime", "gpt-realtime", "realtime api", "realtime-api", "openai realtime", "openai-realtime", "v1/realtime", "live gespräch", "live-gespräch", "live gespraech", "live-gespraech", "sprachgespräch", "sprachgespraech", "sprachgespräche", "session.delegation", "responses delegation", "responses-delegation", "client delegation", "client-delegation", "conversation.item.truncate", "input_audio_buffer", "session.commentary.append"]),
}


def main():
    try:
        raw = sys.stdin.read()
        data = json.loads(raw) if raw and raw.strip() else {}
    except Exception:
        return 0
    prompt = (data.get("prompt") or "")
    if not isinstance(prompt, str) or not prompt.strip():
        return 0
    low = prompt.lower()
    session = str(data.get("session_id") or "nosess")
    sid = hashlib.sha1(session.encode("utf-8", "replace")).hexdigest()[:10]
    bugs_dir = os.path.join(os.path.expanduser("~"), "proggs", "bugs")
    tmp = tempfile.gettempdir()

    hits = []
    for rel, (name, kws) in AREAS.items():
        if not any(k in low for k in kws):
            continue
        almanach = os.path.join(bugs_dir, rel + ".md")
        if not os.path.isfile(almanach):
            continue
        marker = os.path.join(tmp, "bug-almanac-hint-%s-%s.flag" % (sid, rel.replace("/", "_")))
        if os.path.exists(marker):
            continue  # in dieser Session fuer diesen Bereich schon gehintet
        try:
            with open(marker, "w", encoding="utf-8") as f:
                f.write("1")
        except Exception:
            pass
        hits.append("%s (bugs/%s.md)" % (name, rel))

    # ── Dynamischer Fallback: JEDER nicht kuratierte Almanach wird ueber seinen
    # Dateinamen-als-Phrase grob getriggert (eindeutige Eigennamen als Stichwort).
    # Deckt ALLE Almanache ab (nicht nur die kuratierten oben) UND bleibt zukunftssicher:
    # neue Almanache sind automatisch dabei, ohne Pflege. Die kuratierten AREAS bleiben
    # der praezise Mehrwort-Layer (uebersprungen). Wortgrenzen-Match (\b...\b) haelt
    # Fehlalarme klein; >=4 Zeichen filtert zu kurze/generische Namen.
    try:
        for root, _dirs, files in os.walk(bugs_dir):
            for fn in files:
                if not fn.endswith(".md"):
                    continue
                rel_full = os.path.relpath(os.path.join(root, fn), bugs_dir).replace(os.sep, "/")
                if "/" not in rel_full:
                    continue  # top-level Meta-Dateien (README/SYSTEM/OFFENE-*) sind keine Almanache
                relkey = rel_full[:-3]  # ohne ".md" -> gleiche Form wie die AREAS-keys
                if relkey in AREAS:
                    continue  # schon vom praezisen kuratierten Layer behandelt
                phrase = fn[:-3].replace("-", " ").replace("_", " ").strip().lower()
                if len(phrase) < 4:
                    continue  # zu kurz/generisch -> nur kuratiert behandeln
                if not re.search(r"\b" + re.escape(phrase) + r"\b", low):
                    continue
                marker = os.path.join(tmp, "bug-almanac-hint-%s-%s.flag" % (sid, relkey.replace("/", "_")))
                if os.path.exists(marker):
                    continue
                try:
                    with open(marker, "w", encoding="utf-8") as f:
                        f.write("1")
                except Exception:
                    pass
                disp = fn[:-3].replace("-", " ").replace("_", " ").title()
                hits.append("%s (bugs/%s)" % (disp, rel_full))
    except Exception:
        pass

    if not hits:
        return 0

    msg = ("MOEGLICHER ALMANACH-BEREICH erkannt (semantischer Prompt-Trigger): "
           + "; ".join(hits)
           + ". Falls du hier echte Arbeit planst, lies VOR dem Code den Kurzcheck (Read mit limit=80) "
           + "des passenden Almanachs + der Best-Practices-Gegenseite - auch bei reiner Konzept-/Planungsarbeit "
           + "ohne Datei-Edit (da greift der Datei-Guard nicht). Nur ein Hinweis, kein Block.")
    out = {"hookSpecificOutput": {"hookEventName": "UserPromptSubmit", "additionalContext": msg}}
    try:
        sys.stdout.write(json.dumps(out, ensure_ascii=False))
    except Exception:
        pass
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception:
        sys.exit(0)
