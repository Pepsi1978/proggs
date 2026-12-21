"""OpenLauncher Server: dieselbe Startlogik wie OpenLauncherMac, ohne Oberfläche, für den Hostinger-Server.

Liest dieselben Dateien wie Mac und Windows (models.json, model-defaults.json, Profiles/WorkModes, Profiltexte) und startet jede
CLI in einer eigenen tmux-Sitzung. Vorlage: OpenLauncherMac/OpenLauncher/Services/OpenLauncherService.swift und
InstructionProfileService.swift. Benutzt von der Brücke (bruecke/server_bruecke.py) und der Konsole (web/app.py).

Aufruf von Hand: python3 launcher.py starten --cli claude --modell 'claude-opus-5-6[1m]'
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shlex
import socket
import subprocess
import sys
import time
from pathlib import Path

import efforts as effort_tabelle

HOME = Path.home()
PROGGS = HOME / "proggs"
ZUSTAND = HOME / ".openlauncher"
SITZUNGEN = ZUSTAND / "sitzungen"
SKRIPTE = ZUSTAND / "start"
PROFILE = PROGGS / "OpenLauncher" / "Profiles"
HOOK = PROGGS / "Jarvis" / "werkzeuge" / "pc-bruecke" / "jarvis_hook.py"
ZUSATZ = PROGGS / "OpenLauncherServer" / "server-zusatz.md"
CODEX_ZUHAUSE = ZUSTAND / "codex-home"
BROWSER_START = PROGGS / "OpenLauncherServer" / "browser" / "start.sh"
BROWSER_MCP = PROGGS / "OpenLauncherServer" / "browser" / "mcp.sh"
BROWSER_FREI_S = 1800  # so lange ohne Verbindung läuft der Browser weiter, danach gibt er seinen Speicher frei
RECHNER = "Hostinger-Server"
TMUX = ["tmux", "-L", "jarvis"]
PROFIL_IDS = ("minimal", "standard", "strict")
MODUS_IDS = ("frei", "schnell", "normal", "gruendlich")
CLIS = ("claude", "codex", "opencode", "kimi", "antigravity")
# Was die CLIs annehmen, gleiche Listen wie EFFORTS in OpenLauncherKatalog.kt; was die Liste nicht kennt, ließe starten() still weg.
EFFORTS = {"claude": ["low", "medium", "high", "xhigh", "max"], "codex": ["low", "medium", "high", "xhigh", "max", "ultra"],
           "opencode": ["none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra", "thinking"], "kimi": ["low", "high", "max"],
           "antigravity": ["low", "medium", "high", "xhigh", "max"]}
NUR_LOKAL = ("lmstudio",)  # läuft auf Franks eigenem Rechner, nicht auf einem Server ohne Grafikkarte
# 2 vCPU, 8 GB, nebenbei Second Brain und Jarvis-Relay: mehr vertragen die Sitzungen nicht (OpenLauncherServer/PLAN.md).
MAX_ARBEITEND = 2
MAX_OFFEN = 4
ARBEITET_S = 180  # CLIs ohne Hooks: so lange nach der letzten Ausgabe gilt die Sitzung als arbeitend
SCHLIESSBAR_S = 1800  # eine untätige CLI darf für einen neuen Auftrag erst nach dieser Zeit weichen
UNTAETIG_ZU_S = 12 * 3600  # danach schließt der Launcher eine untätige CLI (länger wartet auch kein Warter auf Nachträge)
FREI_ZU_S = 24 * 3600  # freie PowerShells: Eine vergessene hielte sonst das PowerShell-Update für immer auf
INTERN = ("basis", "browser")  # tmux-Sitzungen des Dienstes, nie zum Anzeigen oder Schließen
NAME = re.compile(r"[A-Za-z0-9._-]{1,80}")
# Einzige Liste der Werkzeugpfade für Startskripte und CLI-Updates (installieren.sh führt für die eigene Shell dieselben).
PFADE = ".local/bin .local/node/bin .kimi-code/bin .agy/bin android-sdk/platform-tools android-sdk/build-tools/36.0.0 android-sdk/cmdline-tools/latest/bin".split()


def _lies(pfad: Path) -> str:
    try:
        return pfad.read_text(encoding="utf-8")
    except OSError:
        return ""


def _schreib(pfad: Path, text: str, rechte: int = 0o644) -> None:
    """Atomar, auch bei parallelen Fäden; Zugangsdaten sind schon beim Anlegen nur für den Benutzer lesbar."""
    pfad.parent.mkdir(parents=True, exist_ok=True)
    neu = pfad.with_name(pfad.name + f".{os.getpid()}.{time.time_ns()}.neu")
    with os.fdopen(os.open(neu, os.O_WRONLY | os.O_CREAT | os.O_EXCL, rechte), "w", encoding="utf-8") as f:
        f.write(text)
    os.replace(neu, pfad)


def pruefe_name(name: str) -> str:
    if not NAME.fullmatch(name) or name in INTERN:
        raise ValueError("Ungültiger Sitzungsname")
    return name


def _uebersetzt(text: str) -> str:
    """Die Profiltexte sind für den Mac geschrieben; der Pfadanteil ist das Einzige, was hier anders ist."""
    return text.replace("/Users/frank", str(HOME))


def pruefe_wahl(profil: str, modus: str) -> None:
    if profil not in PROFIL_IDS:
        raise ValueError(f"Unbekanntes Profil: {profil}")
    if modus not in MODUS_IDS:
        raise ValueError(f"Unbekannter Modus: {modus}")


def regeltext(quelle: Path, modus: str) -> str:
    """Profil und Modus wie composeClaudeContext am Mac, dahinter die Server-Regeln: Sie gehen beiden vor."""
    teile = [_uebersetzt(_lies(quelle)).strip(), _lies(PROFILE / "WorkModes" / f"{modus}.md").strip(), _uebersetzt(_lies(ZUSATZ)).strip()]
    return "\n\n".join(t for t in teile if t) + "\n"


# ---------------------------------------------------------------- Repo

def repo_abgleich() -> dict:
    """Spult vor. Die aktive AGENTS.md bleibt unberührt, denn sie ist im Repo ignoriert. Das Ergebnis steht im Reiter System, ein Fehlschlag
    verhindert keinen Start."""
    try:
        # Wie OpenLauncher Windows/Mac: fetch plus merge --ff-only. Ein "pull" rebased hier (pull.rebase) und scheitert an jeder
        # offenen Änderung, etwa der von Claude Code umsortierten .claude/settings.local.json; dann blieb das Repo stehen.
        ergebnis = subprocess.run(["git", "-C", str(PROGGS), "fetch", "--quiet"], capture_output=True, text=True, timeout=120, stdin=subprocess.DEVNULL)
        if ergebnis.returncode == 0:
            ergebnis = subprocess.run(["git", "-C", str(PROGGS), "merge", "--ff-only", "--quiet", "@{u}"], capture_output=True, text=True, timeout=120, stdin=subprocess.DEVNULL)
        stand = {"ok": ergebnis.returncode == 0, "meldung": ergebnis.stderr.strip()[-300:]}
    except (subprocess.TimeoutExpired, OSError) as fehler:
        stand = {"ok": False, "meldung": str(fehler)[-300:]}
    stand["zeit"] = time.strftime("%d.%m.%Y %H:%M")
    _schreib(ZUSTAND / "repo-status.json", json.dumps(stand, ensure_ascii=False))
    # Android-Apps mit neuem Stand im Hintergrund vorbauen (kern/vorwaermen.py, löst sich selbst vom Dienst; prüft nur Hashes, wenn nichts neu ist).
    try:
        subprocess.run([sys.executable, str(Path(__file__).resolve().parent / "vorwaermen.py"), "start"], timeout=30, stdin=subprocess.DEVNULL, capture_output=True)
    except (subprocess.TimeoutExpired, OSError):
        pass
    return stand


# ---------------------------------------------------------------- Claude Code

def _skills_verlinken(ziel: Path) -> None:
    quelle = PROFILE / "ClaudeCode" / "standard" / "skills"
    ziel.parent.mkdir(parents=True, exist_ok=True)
    if ziel.is_symlink() or not ziel.exists():
        if ziel.is_symlink():
            ziel.unlink()
        ziel.symlink_to(quelle)


def globale_skills() -> None:
    _skills_verlinken(HOME / ".claude" / "skills")
    _skills_verlinken(HOME / ".agents" / "skills")


def claude_ordner(profil: str) -> Path:
    return ZUSTAND / "claude" / profil


def claude_vorbereiten(profil: str, modus: str) -> Path:
    """Gegenstück zu ensureClaudeConfigDir. Der Ordner liegt außerhalb des Repos: Alles darin entsteht aus den Mac-Profilen."""
    pruefe_wahl(profil, modus)
    ordner = claude_ordner(profil)
    ordner.mkdir(parents=True, exist_ok=True)
    mac = PROFILE / "ClaudeCodeMac" / profil
    _schreib(ordner / "CLAUDE.md", regeltext(PROFILE / "ClaudeCodeMac" / "sources" / f"{profil}.md", modus))
    einstellungen = json.loads(_lies(mac / "settings.json") or "{}")
    # Der Login-Abgleich der Profile spricht den macOS-Schlüsselbund an; hier erledigt ihn _login_abgleich.
    for art, eintraege in list((einstellungen.get("hooks") or {}).items()):
        einstellungen["hooks"][art] = [e for e in eintraege if not any("claude-login-sync" in h.get("command", "") for h in e.get("hooks", []))]
    einstellungen.pop("_comment", None)
    # Remote Control bekommt nur ein Jarvis-Auftrag (--remote-control), nicht jeder Start aus der Konsole.
    einstellungen["remoteControlAtStartup"] = False
    _schreib(ordner / "settings.json", _uebersetzt(json.dumps(einstellungen, ensure_ascii=False, indent=2)))
    for teil in ("agents", "commands", "rules"):
        link, quelle = ordner / teil, mac / teil
        if link.is_symlink() and not link.exists():
            link.unlink()
        if quelle.is_dir() and not link.exists():
            link.symlink_to(quelle)
    _skills_verlinken(ordner / "skills")
    globale_skills()
    _login_abgleich(ordner)
    _erststart_setzen(ordner)
    return ordner


def _ablauf(pfad: Path) -> int:
    try:
        return int(json.loads(_lies(pfad))["claudeAiOauth"]["expiresAt"])
    except (ValueError, KeyError, TypeError):
        return -1


def _login_abgleich(ziel: Path) -> None:
    """Jedes Profil hat einen eigenen Ordner, die Anmeldung gilt aber für alle: den jüngsten Login in das gewählte Profil spiegeln.
    Auf Linux liegt er als Datei .credentials.json im Ordner."""
    kandidaten = sorted((claude_ordner(p) / ".credentials.json" for p in PROFIL_IDS), key=_ablauf)
    bester = kandidaten[-1]
    datei = ziel / ".credentials.json"
    if _ablauf(bester) > _ablauf(datei):
        _schreib(datei, _lies(bester), 0o600)


def _erststart_setzen(ordner: Path) -> None:
    """Ohne diese Angaben bliebe eine unbeaufsichtigte Sitzung bei Einrichtung und Vertrauensfrage stehen. Claude schreibt die Datei selbst
    laufend: Nur schreiben, wenn etwas fehlt, und nie über eine gerade unlesbare Datei."""
    pfad = ordner / ".claude.json"
    try:
        daten = json.loads(_lies(pfad) or "{}")
    except ValueError:
        return
    projekt = daten.get("projects", {}).get(str(PROGGS), {})
    # Der Werbedialog für die Vollbildanzeige erscheint nach der ersten Antwort und fängt jede weitere Eingabe ab, auch Nachträge.
    if daten.get("hasCompletedOnboarding") and daten.get("bypassPermissionsModeAccepted") and projekt.get("hasTrustDialogAccepted") and daten.get("fullscreenUpsellSeenCount", 0) >= 99 and "chrome-devtools" in daten.get("mcpServers", {}):
        return
    daten.update(hasCompletedOnboarding=True, bypassPermissionsModeAccepted=True, fullscreenUpsellSeenCount=99)
    daten.setdefault("mcpServers", {})["chrome-devtools"] = {"type": "stdio", "command": "bash", "args": [str(BROWSER_MCP)]}
    daten.setdefault("theme", "dark")
    daten.setdefault("projects", {}).setdefault(str(PROGGS), {}).update(hasTrustDialogAccepted=True, hasCompletedProjectOnboarding=True)
    _schreib(pfad, json.dumps(daten, ensure_ascii=False, indent=2), 0o600)


def claude_anmeldung(profil: str = "minimal") -> str:
    """lokal, abgemeldet oder unbekannt, wie die Mac-Brücke; gelesen wird nur „loggedIn“."""
    ordner = claude_ordner(profil)
    try:
        ordner.mkdir(parents=True, exist_ok=True)
        _login_abgleich(ordner)
        aus = subprocess.run([str(HOME / ".local" / "bin" / "claude"), "auth", "status", "--json"], env=dict(os.environ, CLAUDE_CONFIG_DIR=str(ordner)),
                             capture_output=True, text=True, timeout=15, stdin=subprocess.DEVNULL).stdout
        angemeldet = json.loads(aus or "{}").get("loggedIn")
    except Exception:
        return "unbekannt"
    return "lokal" if angemeldet is True else "abgemeldet" if angemeldet is False else "unbekannt"


def _jarvis_hooks() -> dict:
    """Dieselben Hooks wie OpenLauncherService.jarvisHooksNode am Mac."""
    befehl = f'python3 "{HOOK}"'

    def eintrag(matcher, art, timeout, hintergrund=False):
        hook = {"type": "command", "command": f"{befehl} {art}", "timeout": timeout}
        if hintergrund:
            hook["async"] = True
        e = {"hooks": [hook]}
        if matcher is not None:
            e["matcher"] = matcher
        return e

    warter = {"hooks": [{"type": "command", "command": f"{befehl} warte", "timeout": 43200, "asyncRewake": True,
                         "rewakeSummary": "Nachtrag von Frank über Jarvis"}]}
    return {"PostToolUse": [eintrag("*", "post", 15, True)], "PostToolUseFailure": [eintrag("Bash|PowerShell", "post", 15, True)],
            "PreToolUse": [eintrag("AskUserQuestion", "frage", 660), eintrag("*", "puls", 10, True)],
            "Stop": [eintrag(None, "stop", 660), warter], "StopFailure": [eintrag(None, "fehlschlag", 30)], "SessionStart": [warter]}


def _stand_hooks() -> dict:
    """Arbeitet Claude oder ist der Zug zu Ende? Die Hooks wissen es; die Terminalausgabe nicht (die Statuszeile zeichnet sich jede Minute neu)."""
    def merke(endung, matcher=None):
        e = {"hooks": [{"type": "command", "command": f'[ -z "$OL_SITZUNG" ] || : > "$HOME/.openlauncher/sitzungen/$OL_SITZUNG.{endung}"', "timeout": 5, "async": True}]}
        if matcher:
            e["matcher"] = matcher
        return e
    # Laufendes Werkzeug für die Brücke (Jarvis erfährt so von langen Befehlen): Der Hook bekommt Name und Eingabe als JSON.
    laeuft = {"matcher": "*", "hooks": [{"type": "command", "command": '[ -z "$OL_SITZUNG" ] || cat > "$HOME/.openlauncher/sitzungen/$OL_SITZUNG.werkzeug"', "timeout": 5, "async": True}]}
    fertig = {"matcher": "*", "hooks": [{"type": "command", "command": '[ -z "$OL_SITZUNG" ] || rm -f "$HOME/.openlauncher/sitzungen/$OL_SITZUNG.werkzeug"', "timeout": 5, "async": True}]}
    return {"UserPromptSubmit": [merke("aktiv")], "PreToolUse": [merke("aktiv", "*"), laeuft], "PostToolUse": [merke("aktiv", "*"), fertig],
            "PostToolUseFailure": [fertig], "Stop": [merke("ruhe")], "StopFailure": [merke("ruhe")]}


# ---------------------------------------------------------------- Codex, Kimi, Antigravity, OpenCode

def agents_aktivieren(profil: str, modus: str) -> None:
    """Gegenstück zu activateCodexProjectAgents. Die Datei ist im Repo ignoriert, die Server-Fassung kommt also in keinen Commit."""
    pruefe_wahl(profil, modus)
    _schreib(PROGGS / "AGENTS.md", regeltext(PROFILE / "OpenCodeMac" / profil / "AGENTS.md", modus))


def codex_zuhause() -> Path:
    """Eigenes Zuhause wie am Mac: keine globale AGENTS.md, keine Plugins, als MCP-Server die Browser-Steuerung (Jarvis und Second Brain trägt mcp_anbindung.py ein, darum nur für den Benutzer lesbar). Die Anmeldung liegt ebenfalls hier."""
    zuhause = CODEX_ZUHAUSE
    zuhause.mkdir(parents=True, exist_ok=True)
    _schreib(zuhause / "AGENTS.md", "")
    konfig = zuhause / "config.toml"
    if not konfig.exists():
        _schreib(konfig, f'# Von OpenLauncher Server angelegt. Codex ergänzt hier selbst seine Vertrauensstufen.\n\n[projects."{PROGGS}"]\ntrust_level = "trusted"\n', 0o600)
    if "mcp_servers.chrome-devtools" not in _lies(konfig):
        _schreib(konfig, _lies(konfig).rstrip("\n") + f'\n\n[mcp_servers.chrome-devtools]\ncommand = "bash"\nargs = ["{BROWSER_MCP}"]\n', 0o600)
    globale_skills()
    return zuhause


def opencode_plugin() -> None:
    quelle, ziel = PROGGS / "opencode-setup" / "plugins" / "jarvis-auftrag.js", HOME / ".config" / "opencode" / "plugins" / "jarvis-auftrag.js"
    if quelle.exists() and _lies(ziel) != _lies(quelle):
        _schreib(ziel, _lies(quelle))


def _kimi_effort(alias: str, effort: str) -> None:
    pfad = HOME / ".kimi-code" / "config.toml"
    zeilen, abschnitt = _lies(pfad).split("\n"), ""
    for i, zeile in enumerate(zeilen):
        t = zeile.strip()
        if t.startswith("["):
            abschnitt = t
            continue
        schluessel = t.split("=", 1)[0].strip()
        if (abschnitt == "[thinking]" and schluessel == "effort") or (abschnitt == f'[models."{alias}"]' and schluessel == "default_effort"):
            zeilen[i] = f'{schluessel} = "{effort}"'
    if pfad.exists():
        _schreib(pfad, "\n".join(zeilen), 0o600)


# ---------------------------------------------------------------- Startskripte

KOPF = """#!/bin/bash
# Von OpenLauncher Server erzeugtes Startskript.
export TZ=Europe/Berlin LANG=C.UTF-8 LC_ALL=C.UTF-8 TERM=xterm-256color COLORTERM=truecolor
export JARVIS_SERVER=1 JARVIS_RECHNER={rechner} OL_SITZUNG={name}
export PATH="{pfad}:$PATH"
# Ohne das Präfix landete npm install -g im Node-Ordner, den das tägliche Update austauscht.
export ANDROID_HOME="$HOME/android-sdk" ANDROID_SDK_ROOT="$HOME/android-sdk" NPM_CONFIG_PREFIX="$HOME/.local"
export JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$(command -v java)")")")"
unset NO_COLOR FORCE_COLOR CLICOLOR CLICOLOR_FORCE AI_AGENT GIT_TERMINAL_PROMPT JARVIS_AUFTRAG_ID JARVIS_CLI JARVIS_ELTERN_PID
printf '\\033]0;%s\\a' {titel}
cd {ordner} || exit 1
{auftrag_id}
PROMPT=""
[ -n {prompt_datei} ] && [ -f {prompt_datei} ] && PROMPT="$(cat {prompt_datei})"
"""

# Nach dem Ende bleibt die Sitzung als Shell offen, wie der Terminal-Tab am Mac. Die Konsole zeigt sie dann als „beendet“.
# Die Merkdatei sagt der Konsole, dass die CLI beendet ist: tmux nennt auch während des Laufs „bash“ (Skript ohne Job-Steuerung).
FUSS = """
: > "$HOME/.openlauncher/sitzungen/{name}.fertig"
echo
echo "[OpenLauncher] Die CLI ist beendet. Diese Sitzung lässt sich in der Konsole schließen."
# Erst auf Zuruf: Eine PowerShell belegt 100 MB, die sich sonst der nächste Android-Bau teilen müsste, und hielte ihr eigenes Update auf.
echo "[OpenLauncher] Eingabetaste öffnet eine PowerShell."
read -r _
command -v pwsh >/dev/null && exec pwsh -l
exec bash -l
"""


def _claude_rumpf(modell: str, effort: str, profil: str, modus: str, titel: str, nummer: str) -> str:
    ordner = claude_vorbereiten(profil, modus)
    einstellungen = SKRIPTE / f"settings-{time.time_ns()}.json"
    hooks = _stand_hooks()
    if nummer:
        for art, eintraege in _jarvis_hooks().items():
            hooks.setdefault(art, []).extend(eintraege)
    _schreib(einstellungen, json.dumps({"model": modell, "effortLevel": effort, "hooks": hooks}, ensure_ascii=False))
    q = shlex.quote
    argumente = f"--dangerously-skip-permissions --settings {q(str(einstellungen))} --model {q(modell)}"
    if effort:
        argumente += f" --effort {q(effort)}"
    if nummer:
        argumente += f" --remote-control {q(titel)}"
    return f'''export CLAUDE_CONFIG_DIR={q(str(ordner))}
if [ -n "$PROMPT" ]; then claude {argumente} "$PROMPT"; else claude {argumente}; fi
'''


def _codex_rumpf(modell: str, effort: str, profil: str, modus: str) -> str:
    agents_aktivieren(profil, modus)
    zuhause = codex_zuhause()
    q = shlex.quote
    stufe = ""
    if modell.lower().endswith("-fast"):
        modell, stufe = modell[:-5], " -c 'service_tier=\"priority\"'"
    argumente = f"--dangerously-bypass-approvals-and-sandbox --search -C {q(str(PROGGS))} -m {q(modell)} -c 'project_doc_max_bytes=1048576'{stufe}"
    if effort:
        argumente += " -c " + q(f'model_reasoning_effort="{effort}"')
    return f'''export CODEX_HOME={q(str(zuhause))}
if [ -n "$PROMPT" ]; then codex {argumente} "$PROMPT"; else codex {argumente}; fi
'''


def pruefe_start(cli: str, anbieter: str, profil: str, modus: str) -> None:
    """Vor dem Aufräumen aufrufen: Für einen Auftrag, der hier nie startet, darf keine offene Sitzung weichen."""
    if cli not in CLIS:
        raise ValueError(f"Unbekanntes CLI: {cli}")
    if anbieter.lower() in NUR_LOKAL:
        raise ValueError("LM-Studio-Modelle laufen nur auf deinem eigenen Rechner, nicht auf dem Hostinger-Server.")
    pruefe_wahl(profil, modus)


def quellstand(weitere: tuple | list = ()) -> dict:
    """Änderungszeiten von kern/*.py und [weitere] für die Neustart-Wache von Brücke und Konsole. Fehlt eine Datei, steht dort None:
    Auch das zählt als neue Fassung, und neu angelegte Module fallen ebenfalls auf. Eine feste Liste bräche bei einer gelöschten Datei."""
    stand = {}
    for datei in [*Path(__file__).resolve().parent.glob("*.py"), *weitere]:
        try:
            stand[str(datei)] = datei.stat().st_mtime
        except OSError:
            stand[str(datei)] = None
    return stand


def _lies_json(pfad: Path, standard):
    """Die Datei, wenn sie gültiges JSON von derselben Art wie [standard] ist (Liste oder Objekt), sonst [standard]."""
    try:
        wert = json.loads(_lies(pfad) or "null")
    except ValueError:
        return standard
    return wert if isinstance(wert, type(standard)) else standard


def _gemerkte_stufen() -> dict:
    return _lies_json(PROGGS / "OpenLauncher" / "effort-stufen.json", {})


def _anzeigename(anbieter: str, slug: str) -> str:
    for gruppe in _lies_json(PROGGS / "OpenLauncher" / "models.json", []):
        for m in gruppe.get("Models") or [] if isinstance(gruppe, dict) else []:
            if m.get("Slug") == slug and str(m.get("ProviderId", "")).lower() == anbieter:
                return m.get("DisplayName") or slug
    return slug


def _whitelist(anbieter: str) -> list | None:
    """Die Whitelist des Anbieters aus der globalen OpenCode-Konfiguration, None ohne Whitelist. Die Datei ist JSON mit Kommentaren, daher gezielt per Muster."""
    ordner = HOME / ".config" / "opencode"
    text = _lies(ordner / "opencode.jsonc") or _lies(ordner / "opencode.json")
    treffer = re.search(rf'"{re.escape(anbieter)}"\s*:\s*\{{(?:(?!"models").){{0,600}}?"whitelist"\s*:\s*\[([^\]]*)\]', text, re.S)
    return re.findall(r'"([^"]+)"', treffer.group(1)) if treffer else None


def _opencode_rumpf(modell: str, anbieter: str, effort: str, profil: str, modus: str, name: str) -> str:
    agents_aktivieren(profil, modus)
    opencode_plugin()
    globale_skills()
    q = shlex.quote
    # Der Slug kann selbst Schrägstriche tragen (openrouter: moonshotai/kimi-k3); der Anbieter gehört immer davor, wie ModelEntry.ModelString.
    lokal = effort_tabelle.lokaler_slug(anbieter, modell) if anbieter else modell
    kennung = f"{anbieter}/{lokal}" if anbieter else modell
    # OpenCode kennt den Anbieter nvidia nur mit diesem Schlüssel in der Umgebung (BuildNvidiaKeyScript am PC: letzte Zeile, ohne Rand und Anführungszeichen).
    nvidia = ""
    if anbieter == "nvidia":
        nvidia = '''NVIDIA_WERT="$(sed -n 's/^[[:space:]]*NVIDIA_API_KEY[[:space:]]*=[[:space:]]*//p' "$HOME/SK/NvidiaDev/.env" 2>/dev/null | tail -1 | tr -d "\\"'\\r" | sed 's/[[:space:]]*$//')"
[ -n "$NVIDIA_WERT" ] && export NVIDIA_API_KEY="$NVIDIA_WERT"
[ -n "${NVIDIA_API_KEY:-}" ] || { echo "[OpenLauncher] Kein NVIDIA-Schlüssel in ~/SK/NvidiaDev/.env, OpenCode kennt den Anbieter dann nicht."; sleep 5; }
'''
    # Wie patchModelVariantState am Mac: Die Oberfläche von OpenCode kennt --variant nicht, die Stufe steht in ihrem Zustand.
    zustand = HOME / ".local" / "state" / "opencode" / "model.json"
    try:
        daten = json.loads(_lies(zustand) or "{}")
    except ValueError:
        daten = {}
    if effort and effort != "none":
        daten.setdefault("variant", {})[kennung] = effort
    else:
        daten.setdefault("variant", {}).pop(kennung, None)
    _schreib(zustand, json.dumps(daten, ensure_ascii=False))
    # Auch OpenCode nutzt den einen Browser des Servers, nie einen eigenen je Sitzung.
    # Je Sitzung eine Datei: Parallele Starts überschrieben sich sonst den Modelleintrag.
    profil_datei = SKRIPTE / f"opencode-{name}.json"
    konfig = {"$schema": "https://opencode.ai/config.json", "mcp": {"chrome-devtools": {"type": "local", "command": ["bash", str(BROWSER_MCP)], "enabled": True},
                                                                    "chrome-personal": {"enabled": False}}}
    # Wie PatchDirectModel am PC: Was nicht im Katalog von OpenCode steht, bräche sonst als unbekanntes Modell ab. OpenCode führt den Eintrag mit seinem Katalog zusammen.
    if anbieter:
        eintrag = {"models": {lokal: {"name": _anzeigename(anbieter, modell)}}}
        # Wie am PC: Eine vorhandene Whitelist blendet sonst jedes nicht genannte Modell aus; ergänzt wird nur, was schon eine hat, und die übrigen bleiben darin.
        erlaubt = _whitelist(anbieter)
        if erlaubt is not None and lokal not in erlaubt:
            eintrag["whitelist"] = [*erlaubt, lokal]
        konfig["provider"] = {anbieter: eintrag}
    _schreib(profil_datei, json.dumps(konfig))
    return nvidia + f'''export OPENCODE_CONFIG={q(str(profil_datei))} OPENCODE_DISABLE_CLAUDE_CODE_PROMPT=1 OPENLAUNCHER_MODEL={q(kennung)} OPENLAUNCHER_SOURCE=OpenLauncher OPENLAUNCHER_WORK_MODE={q(modus)}
mkdir -p "$HOME/.local/share/opencode/log/stderr"
FEHLER="$HOME/.local/share/opencode/log/stderr/opencode-stderr-$(date +%Y%m%d-%H%M%S)-$$.log"
if [ -n "$PROMPT" ]; then opencode -m {q(kennung)} --prompt "$PROMPT" 2>"$FEHLER"; else opencode -m {q(kennung)} 2>"$FEHLER"; fi
[ -s "$FEHLER" ] && echo "[OpenLauncher] Fehlerausgaben dieses Laufs: $FEHLER" || rm -f "$FEHLER"
'''


def _kimi_rumpf(modell: str, effort: str, profil: str, modus: str, name: str) -> str:
    agents_aktivieren(profil, modus)
    alias = f"kimi-code/{modell}"
    if effort:
        _kimi_effort(alias, effort)
    q = shlex.quote
    # Kimi kennt keine erste Nachricht für die Oberfläche, nur -p (ein Durchlauf); danach geht dieselbe Sitzung interaktiv weiter.
    # -p läuft ohnehin ohne Rückfragen; zusammen mit --auto bricht Kimi seit 2.4 mit „Cannot combine --prompt with --auto“ ab, der Auftrag käme nie an.
    # Weiter genau mit der Kennung dieses Laufs: -c nähme die neueste Sitzung im Ordner, also womöglich die eines parallelen Auftrags; nur wenn Kimi keine nennt, bleibt -c.
    # script statt einer Pipe: Kimi behält sein Terminal und schreibt sofort. Nur an der Ausgabe erkennt die Konsole, dass die Sitzung arbeitet (ARBEITET_S), und -e liefert den Exit-Code.
    # Scheitert der Lauf, erfährt Jarvis das; die Brücke hat den Start da schon quittiert.
    mitschnitt = q(str(SKRIPTE / f"kimi-{name}.log"))
    fehler = f'''[ -n "${{JARVIS_AUFTRAG_ID:-}}" ] && python3 {q(str(HOOK))} melde fehler "Kimi konnte den Auftrag nicht ausführen (Exit-Code $RC), er ist nicht erledigt. Bitte in der Server-Konsole nachsehen."'''
    return f'''if [ -n "$PROMPT" ]; then
  export PROMPT KIMI_ALIAS={q(alias)}
  : > {mitschnitt}; chmod 600 {mitschnitt}
  script -qefc 'kimi -m "$KIMI_ALIAS" -p "$PROMPT"' {mitschnitt}
  RC=$?
  FORT="$(sed 's/\\x1b\\[[0-9;]*[a-zA-Z]//g' {mitschnitt} | tail -20 | sed -n 's/.*kimi -r \\([^[:space:]]*\\).*/\\1/p' | tail -1)"
  rm -f {mitschnitt}
  if [ "$RC" != 0 ]; then
    {fehler}
    kimi --auto -m {q(alias)}
  elif [ -n "$FORT" ]; then kimi --auto -m {q(alias)} -S "$FORT"
  else kimi --auto -m {q(alias)} -c; fi
else kimi --auto -m {q(alias)}; fi
'''


def _agy_statusleiste() -> str:
    """Trägt die Statusleiste wie OpenLauncher am Mac in die Einstellungen ein; Franks übrige Werte bleiben stehen. Antwortet mit einer Shell-Zeile, falls es nicht ging."""
    ziel = (HOME / ".gemini/antigravity-cli/settings.json").resolve()
    soll = {"type": "command", "command": f"bash {shlex.quote(str(PROGGS / 'claude-code-setup/hooks/statusline.sh'))}", "enabled": True}
    hinweis = "printf '\\033[33m[OpenLauncher] Statusleiste nicht eingerichtet: %s\\033[0m\\n' {}\n"
    text = _lies(ziel)
    try:
        einstellungen = json.loads(text) if text.strip() else {}
    except ValueError:
        einstellungen = None
    if not isinstance(einstellungen, dict):
        return hinweis.format(shlex.quote(f"{ziel} ist kein gültiges JSON-Objekt"))
    if einstellungen.get("statusLine") != soll:
        einstellungen["statusLine"] = soll
        try:
            _schreib(ziel, json.dumps(einstellungen, ensure_ascii=False, indent=2) + "\n", ziel.stat().st_mode & 0o777 if ziel.exists() else 0o644)
        except OSError as e:
            return hinweis.format(shlex.quote(str(e)))
    return ""


def _agy_rumpf(modell: str, effort: str, profil: str, modus: str) -> str:
    agents_aktivieren(profil, modus)
    q = shlex.quote
    stufe = f" --effort {q(effort)}" if effort else ""
    return _agy_statusleiste() + f'''unset GEMINI_API_KEY
if [ -n "$PROMPT" ]; then agy --model {q(modell)}{stufe} --dangerously-skip-permissions -i "$PROMPT"; else agy --model {q(modell)}{stufe} --dangerously-skip-permissions; fi
'''


def _sitzungsname(titel: str) -> str:
    kurz = re.sub(r"[^a-z0-9]+", "-", titel.lower()).strip("-")[:30] or "sitzung"
    return f"{kurz}-{time.strftime('%H%M%S')}-{time.time_ns() % 4096:03x}"


def _sitzungsdateien(name: str) -> list:
    return [SITZUNGEN / f"{name}{endung}" for endung in (".json", ".fertig", ".aktiv", ".ruhe", ".werkzeug")] + [SKRIPTE / f"start-{name}.sh", SKRIPTE / f"auftrag-{name}.txt", SKRIPTE / f"opencode-{name}.json", SKRIPTE / f"kimi-{name}.log"]


def _tmux_starten(name: str, skript: Path) -> None:
    # Ohne den Dienst startete new-session einen eigenen tmux-Server: ohne Konfiguration und ohne Speicherdeckel, im Prozessbaum des Aufrufers.
    if subprocess.run(TMUX + ["has-session", "-t", "=basis"], capture_output=True, timeout=10).returncode != 0:
        raise RuntimeError("Der tmux-Dienst (jarvis-tmux) läuft gerade nicht.")
    ergebnis = subprocess.run(TMUX + ["new-session", "-d", "-s", name, "-x", "120", "-y", "40", "-c", str(PROGGS), f"bash {shlex.quote(str(skript))}"],
                              capture_output=True, text=True, timeout=20)
    if ergebnis.returncode != 0:
        raise RuntimeError(f"tmux konnte die Sitzung nicht starten: {ergebnis.stderr.strip()[:200]}")


def starten(cli: str, modell: str, anbieter: str = "", effort: str = "high", profil: str = "minimal", modus: str = "schnell",
            titel: str = "", prompt: str = "", nummer: str = "") -> str:
    """Startet eine CLI und liefert den Namen der tmux-Sitzung."""
    anbieter = anbieter.lower()
    # Opus/Sonnet 5.6 ersetzen 5.5 (21.12.2026): eine alte Kennung (ältere Jarvis-Fassung, Konsole, Handaufruf) startet mit dem Nachfolger.
    modell = modell.replace("claude-opus-5-5", "claude-opus-5-6").replace("claude-sonnet-5-5", "claude-sonnet-5-6")
    pruefe_start(cli, anbieter, profil, modus)
    if nummer and not re.fullmatch(r"[A-Za-z0-9]{1,20}", nummer):
        raise ValueError("Ungültige Auftragsnummer")
    # Beim Start statt nur im Timer: Eine neue Jarvis-Adresse oder ein neues Profil gilt so sofort. Hier, nicht oben im Modul: mcp_anbindung importiert launcher.
    import mcp_anbindung
    mcp_anbindung.anbinden(cli, profil)
    # Wie am Mac: Was das CLI nicht kennt, entfällt, und das Modell nimmt seine Standardstufe.
    effort = effort if effort in EFFORTS[cli] else ""
    # Eine Stufe, die das Modell nicht hat, entfällt (die Brücke setzt ohne Angabe high). Codex kennt seine Modelle ganz, leer heißt dort: keine Stufe (Mini, Nano).
    # OpenCode: Leer heißt nur „nicht in der Tabelle“; Jarvis erlaubt dann alle Stufen des CLI (OpenLauncherKatalog.aufloesen), und die bleiben.
    if anbieter and cli in ("codex", "opencode"):
        moeglich = effort_tabelle.fuer_cli(anbieter, modell, cli, _gemerkte_stufen())
        if effort not in moeglich and (moeglich or cli == "codex"):
            effort = ""
    aufraeumen()
    repo_abgleich()
    titel = titel or f"{cli}: {modell}"
    name = _sitzungsname(titel)
    SKRIPTE.mkdir(parents=True, exist_ok=True)
    prompt_datei = ""
    if prompt:
        prompt_datei = str(SKRIPTE / f"auftrag-{name}.txt")
        # Ein führender Strich wäre für die CLIs eine Option.
        _schreib(Path(prompt_datei), " " + prompt if prompt.startswith("-") else prompt, 0o600)
    if cli == "claude":
        rumpf = _claude_rumpf(modell, effort, profil, modus, titel, nummer)
    elif cli == "codex":
        rumpf = _codex_rumpf(modell, effort, profil, modus)
    elif cli == "opencode":
        rumpf = _opencode_rumpf(modell, anbieter, effort, profil, modus, name)
    elif cli == "kimi":
        rumpf = _kimi_rumpf(modell, effort, profil, modus, name)
    else:
        rumpf = _agy_rumpf(modell, effort, profil, modus)
    q = shlex.quote
    kopf = KOPF.format(rechner=q(RECHNER), name=q(name), pfad=_pfad(), titel=q(titel), ordner=q(str(PROGGS)), prompt_datei=q(prompt_datei),
                       auftrag_id=f"export JARVIS_AUFTRAG_ID={q(nummer)}" if nummer else "")
    skript = SKRIPTE / f"start-{name}.sh"
    _schreib(skript, kopf + rumpf + FUSS.format(name=name))
    skript.chmod(0o700)
    _schreib(SITZUNGEN / f"{name}.json", json.dumps({"name": name, "titel": titel, "cli": cli, "modell": modell, "anbieter": anbieter, "effort": effort,
                                                     "profil": profil, "modus": modus, "auftrag": nummer, "beginn": int(time.time())}, ensure_ascii=False))
    # Mit einem Auftrag arbeitet die Sitzung sofort; ohne wartet sie auf die erste Eingabe.
    (SITZUNGEN / f"{name}.{'aktiv' if prompt else 'ruhe'}").touch()
    _starten_oder_aufraeumen(name, skript)
    return name


def _pfad() -> str:
    return ":".join(f"$HOME/{p}" for p in PFADE)


def _starten_oder_aufraeumen(name: str, skript: Path) -> None:
    try:
        _tmux_starten(name, skript)
    except Exception:
        for datei in _sitzungsdateien(name):
            datei.unlink(missing_ok=True)
        raise


def anzeige(name: str) -> str:
    """Was die Sitzung gerade im Terminal zeigt."""
    return subprocess.run(TMUX + ["capture-pane", "-p", "-t", f"={name}:"], capture_output=True, text=True, timeout=10).stdout


_BLAETTERN = {}  # Sitzung -> Zeilen, die noch keine ganze Seite ergeben


def rollen(name: str, zeilen: int) -> None:
    """Den Verlauf der Sitzung verschieben: zeilen > 0 zurück, < 0 vor. Oberflächen im Vollbild (OpenCode, Kimi) haben keinen tmux-Verlauf und blättern
    selbst, je 10 Zeilen eine Seite. Ein einziger tmux-Aufruf: Beim Wischen kommen mehrere Befehle pro Sekunde."""
    ziel = f"={pruefe_name(name)}:"
    rest = _BLAETTERN.get(name, 0) + zeilen
    seiten = int(rest / 10)
    _BLAETTERN[name] = rest - seiten * 10
    taste = "PageUp" if seiten > 0 else "PageDown"
    vollbild = f"send-keys -t {ziel} " + " ".join([taste] * abs(seiten)) if seiten else f"select-pane -t {ziel}"
    if zeilen > 0:
        verlauf = f"copy-mode -e -t {ziel} ; send-keys -t {ziel} -X -N {zeilen} scroll-up"
    else:
        verlauf = f"if-shell -F -t {ziel} '#{{pane_in_mode}}' 'send-keys -t {ziel} -X -N {-zeilen} scroll-down'"
    subprocess.run(TMUX + ["if-shell", "-F", "-t", ziel, "#{alternate_on}", vollbild, verlauf], capture_output=True, timeout=5)


def tmux_praefix_aus() -> None:
    """Auch im laufenden tmux, das nie neu startet und tmux.conf nur bei der Installation liest: Sonst käme Strg+B nie bei der CLI an."""
    try:
        subprocess.run(TMUX + ["set-option", "-g", "prefix", "None"], capture_output=True, timeout=5)
    except (subprocess.TimeoutExpired, OSError):
        pass


def verlauf_ende(name: str, nach_unten: bool = False) -> None:
    """Den Verlauf-Modus verlassen; im Verlauf landen Eingaben sonst bei tmux statt bei der CLI. [nach_unten]: der Knopf ⤓, Vollbild-Oberflächen springen ans Ende."""
    ziel = f"={pruefe_name(name)}:"
    _BLAETTERN.pop(name, None)
    verlauf = f"if-shell -F -t {ziel} '#{{pane_in_mode}}' 'send-keys -t {ziel} -X cancel'"
    if nach_unten:
        subprocess.run(TMUX + ["if-shell", "-F", "-t", ziel, "#{alternate_on}", f"send-keys -t {ziel} End", verlauf], capture_output=True, timeout=5)
    else:
        subprocess.run(TMUX + ["if-shell", "-F", "-t", ziel, "#{pane_in_mode}", f"send-keys -t {ziel} -X cancel"], capture_output=True, timeout=5)


def wartet_auf_anmeldung(name: str) -> bool:
    """Steht die frisch gestartete CLI am Anmeldedialog? Dann arbeitet sie nie los, auch wenn der Start gelungen aussieht."""
    aus = anzeige(name)
    return bool(re.search(r"You are currently not signed in|Choose how you want to use Codex|Run /connect to add an AI provider", aus))


def befehl_starten(titel: str, befehl: str, cli: str = "") -> str:
    """Eine freie Sitzung (Shell, Anmeldung): gleiche Umgebung wie die CLIs. Wer hier claude oder codex aufruft, landet in der Anmeldung des
    Minimal-Profils; sonst hieße es dort „nicht angemeldet“, obwohl der Login gilt."""
    name = _sitzungsname(titel)
    claude_vorbereiten("minimal", "schnell")
    befehl = f"export CLAUDE_CONFIG_DIR={shlex.quote(str(claude_ordner('minimal')))} CODEX_HOME={shlex.quote(str(codex_zuhause()))}\n{befehl}"
    q = shlex.quote
    kopf = KOPF.format(rechner=q(RECHNER), name=q(name), pfad=_pfad(), titel=q(titel), ordner=q(str(PROGGS)), prompt_datei="''", auftrag_id="")
    skript = SKRIPTE / f"start-{name}.sh"
    _schreib(skript, kopf + befehl + "\n" + FUSS.format(name=name))
    skript.chmod(0o700)
    _schreib(SITZUNGEN / f"{name}.json", json.dumps({"name": name, "titel": titel, "cli": cli, "frei": True, "beginn": int(time.time())}, ensure_ascii=False))
    _starten_oder_aufraeumen(name, skript)
    return name


# ---------------------------------------------------------------- Sitzungen

def _alter(pfad: Path) -> float | None:
    try:
        return time.time() - pfad.stat().st_mtime
    except OSError:
        return None


def sitzungen() -> list:
    """Alle Sitzungen mit Stand: arbeitet, wartet (CLI offen, Zug zu Ende) oder beendet (nur noch die Shell). Claude meldet das über Hooks,
    die übrigen CLIs nur über ihre Terminalausgabe."""
    aus = subprocess.run(TMUX + ["list-panes", "-a", "-F", "#{session_name}\t#{pane_current_command}\t#{window_activity}\t#{session_attached}"],
                         capture_output=True, text=True, timeout=10).stdout
    jetzt = time.time()
    liste = []
    for zeile in aus.splitlines():
        teile = zeile.split("\t")
        if len(teile) < 4 or teile[0] in INTERN:
            continue
        name, befehl, aktiv = teile[0], teile[1], int(teile[2] or 0)
        try:
            meta = json.loads(_lies(SITZUNGEN / f"{name}.json") or "{}")
        except ValueError:
            meta = {}
        still = int(jetzt - aktiv)
        seit_aktiv, seit_ruhe = _alter(SITZUNGEN / f"{name}.aktiv"), _alter(SITZUNGEN / f"{name}.ruhe")
        if (SITZUNGEN / f"{name}.fertig").exists():
            stand = "beendet"
        elif meta.get("cli") == "claude" and not meta.get("frei") and (seit_aktiv is not None or seit_ruhe is not None):
            arbeitet = seit_ruhe is None or (seit_aktiv is not None and seit_aktiv < seit_ruhe)
            stand = "arbeitet" if arbeitet else "wartet"
            if not arbeitet:
                still = int(seit_ruhe)
        else:
            stand = "arbeitet" if still < ARBEITET_S else "wartet"
        liste.append({**meta, "name": name, "titel": meta.get("titel") or name, "stand": stand, "still_s": still, "befehl": befehl,
                      "angezeigt": teile[3] != "0"})
    return sorted(liste, key=lambda s: -s.get("beginn", 0))


def schliessen(name: str) -> None:
    """Beendet die Sitzung samt CLI und räumt ihre Dateien weg."""
    pruefe_name(name)
    subprocess.run(TMUX + ["kill-session", "-t", f"={name}"], capture_output=True, timeout=10)
    for datei in _sitzungsdateien(name):
        datei.unlink(missing_ok=True)


def browser_laeuft() -> bool:
    return subprocess.run(TMUX + ["has-session", "-t", "=browser"], capture_output=True, timeout=5).returncode == 0


def browser_starten() -> None:
    """Der eine Chrome des Servers auf dem unsichtbaren Bildschirm :99, nur bei Bedarf: Er belegt rund 500 MB. Läuft im tmux-Dienst, also unter dessen Speicherdeckel."""
    if not browser_laeuft():
        # Wie _tmux_starten: Ohne den Dienst entstünde ein tmux ohne Speicherdeckel.
        if subprocess.run(TMUX + ["has-session", "-t", "=basis"], capture_output=True, timeout=10).returncode != 0:
            raise RuntimeError("Der tmux-Dienst (jarvis-tmux) läuft gerade nicht.")
        ergebnis = subprocess.run(TMUX + ["new-session", "-d", "-s", "browser", f"bash {shlex.quote(str(BROWSER_START))}"], capture_output=True, text=True, timeout=10)
        if ergebnis.returncode != 0:
            raise RuntimeError(f"tmux konnte den Browser nicht starten: {ergebnis.stderr.strip()[:200]}")
    (ZUSTAND / "browser-benutzt").touch()
    for _ in range(40):
        try:
            with socket.create_connection(("127.0.0.1", 9222), timeout=0.5):
                return
        except OSError:
            time.sleep(0.5)
    raise RuntimeError("Der Browser ist nicht gestartet.")


def _browser_aufraeumen() -> None:
    try:
        if not browser_laeuft():
            return
        verbunden = subprocess.run(["ss", "-Htn", "state", "established", "( sport = :9222 or sport = :5900 )"], capture_output=True, text=True, timeout=5).stdout.strip()
    except (subprocess.TimeoutExpired, OSError):
        # Nur Aufräumen: Es darf keinen Start einer Sitzung scheitern lassen.
        return
    merke = ZUSTAND / "browser-benutzt"
    if verbunden:
        merke.touch()
    elif (_alter(merke) or BROWSER_FREI_S + 1) > BROWSER_FREI_S:
        subprocess.run(TMUX + ["kill-session", "-t", "=browser"], capture_output=True, timeout=10)


def aufraeumen() -> None:
    """Schließt Beendete nach einer Stunde und untätige CLIs nach UNTAETIG_ZU_S. Offene Terminals und eine gerade angezeigte Sitzung bleiben,
    und Dateien von Sitzungen, die es nicht mehr gibt (etwa nach einem Neustart von tmux), verschwinden."""
    _browser_aufraeumen()
    alle = sitzungen()
    for s in alle:
        if s["angezeigt"]:
            continue
        if (s["stand"] == "beendet" and s["still_s"] > 3600) or (s["stand"] == "wartet" and s["still_s"] > (FREI_ZU_S if s.get("frei") else UNTAETIG_ZU_S)):
            schliessen(s["name"])
    lebend = {s["name"] for s in alle}
    for datei in list(SITZUNGEN.glob("*")) if SITZUNGEN.exists() else []:
        alter = _alter(datei)
        if datei.stem not in lebend and alter is not None and alter > 3600:
            datei.unlink(missing_ok=True)
    for datei in list(SKRIPTE.glob("*")) if SKRIPTE.exists() else []:
        alter = _alter(datei)
        if alter is not None and alter > 14 * 86400:
            datei.unlink(missing_ok=True)


def _schliessbar(alle: list) -> list:
    return [s for s in alle if not s.get("frei") and s["stand"] == "wartet" and not s["angezeigt"] and s["still_s"] > SCHLIESSBAR_S]


def belegt(alle: list | None = None) -> bool:
    """Der Server nimmt keinen weiteren Auftrag: Zu viele arbeiten, oder zu viele sind offen und keine davon darf weichen."""
    alle = sitzungen() if alle is None else alle
    offen = [s for s in alle if not s.get("frei") and s["stand"] != "beendet"]
    if sum(s["stand"] == "arbeitet" for s in offen) >= MAX_ARBEITEND:
        return True
    return len(offen) >= MAX_OFFEN and not _schliessbar(alle)


def platz_schaffen() -> None:
    """Vor einem neuen Auftrag: Wäre MAX_OFFEN erreicht, weicht die am längsten untätige CLI. Eine Rückfrage zählt bei Claude als arbeitend und bleibt."""
    alle = sitzungen()
    offen = [s for s in alle if not s.get("frei") and s["stand"] != "beendet"]
    frei = _schliessbar(alle)
    if len(offen) >= MAX_OFFEN and frei:
        schliessen(max(frei, key=lambda s: s["still_s"])["name"])


def _mit_anordnung(gruppen: list) -> list:
    """Legt die gemeinsame Anordnung (OpenLauncher/model-layout.json) über models.json, wie ModelRegistry.ApplyLayout
    in OpenLauncher: Gruppen- und Modellreihenfolge, Ausgeblendet, eigene Namen, eigene Modelle, entfernte Modelle."""
    anordnung = _lies_json(PROGGS / "OpenLauncher" / "model-layout.json", {})
    if not isinstance(anordnung, dict) or not anordnung:
        return gruppen
    def nach_id(karte, gid):
        if not isinstance(karte, dict):
            return None
        return next((v for k, v in karte.items() if k.lower() == gid.lower()), None)
    folge = [str(g).lower() for g in anordnung.get("Gruppen") or []]
    gruppen = [g for g in gruppen if isinstance(g, dict)]
    gruppen.sort(key=lambda g: folge.index(str(g.get("Id", "")).lower()) if str(g.get("Id", "")).lower() in folge else len(folge))
    for gruppe in gruppen:
        gid = str(gruppe.get("Id", ""))
        eintraege = nach_id(anordnung.get("Modelle"), gid)
        if not isinstance(eintraege, list):
            continue
        entfernt = {str(x).lower() for x in nach_id(anordnung.get("Entfernt"), gid) or []}
        alle = {str(m.get("Slug", "")).lower(): m for m in gruppe.get("Models") or [] if isinstance(m, dict) and m.get("Slug")}
        neu, bekannt = [], set()
        for e in eintraege:
            slug = str(e.get("Slug", "")) if isinstance(e, dict) else ""
            if not slug or slug.lower() in bekannt:
                continue
            bekannt.add(slug.lower())
            m = alle.get(slug.lower())
            if m is None:
                if not e.get("Eigen"):
                    continue
                m = {"Slug": slug, "DisplayName": e.get("Name") or slug, "ProviderId": gruppe.get("ProviderId"),
                     "ProviderName": gruppe.get("ProviderName"), "IsUserDefined": True}
            m = dict(m)
            m["IsHidden"] = bool(e.get("Ausgeblendet"))
            if e.get("EigenerName") and e.get("Name"):
                m["DisplayName"] = e["Name"]
            neu.append(m)
        neu += [m for k, m in alle.items() if k not in bekannt and k not in entfernt]
        gruppe["Models"] = neu
    return gruppen


def katalog() -> dict:
    """Modelle, Standards und Wahlmöglichkeiten für den Reiter OpenLauncher, gleiche Regeln wie OpenLauncherKatalog.kt in Jarvis."""
    modelle = []
    gruppen = _mit_anordnung(_lies_json(PROGGS / "OpenLauncher" / "models.json", []))
    standards = _lies_json(PROGGS / "OpenLauncher" / "model-defaults.json", {})
    gemerkt = _gemerkte_stufen()
    for gruppe in gruppen:
        anbieter = str(gruppe.get("ProviderId") or gruppe.get("Id") or "").lower()
        if anbieter in NUR_LOKAL:
            continue
        verborgen = set(gruppe.get("HiddenModelSlugs") or [])
        for m in gruppe.get("Models") or []:
            slug = m.get("Slug", "")
            if not slug or m.get("IsHidden") or slug in verborgen:
                continue
            standard = standards.get(effort_tabelle.modell_string(anbieter, slug)) or {}
            clis = clis_fuer(anbieter)
            modelle.append({"slug": slug, "name": m.get("DisplayName") or slug, "anbieter": anbieter, "gruppe": gruppe.get("Title") or anbieter,
                            "clis": clis, "profil": standard.get("ProfileId") or "minimal", "modus": standard.get("WorkModeId") or "schnell",
                            "effort": standard.get("ThinkingValue") or "high", "cli": standard.get("CliTargetId") or "",
                            # Wie der Knopf in Jarvis: je Modell nur die Stufen, die OpenLauncher ihm anbietet, und davon nur, was starten() auch weitergibt.
                            "efforts": {c: [e for e in effort_tabelle.fuer_cli(anbieter, slug, c, gemerkt) if e in EFFORTS[c]] for c in clis}})
    return {"modelle": modelle, "profile": list(PROFIL_IDS), "modi": list(MODUS_IDS)}


def clis_fuer(anbieter: str) -> list:
    if anbieter == "anthropic":
        return ["claude"]
    if anbieter == "openai":
        return ["codex", "opencode"]
    if anbieter == "kimi-code-plan-global":
        return ["kimi", "opencode"]
    if anbieter == "google":
        return ["antigravity", "opencode"]
    return ["opencode"]


def main() -> int:
    teil = argparse.ArgumentParser(description="OpenLauncher Server")
    unter = teil.add_subparsers(dest="aktion", required=True)
    s = unter.add_parser("starten")
    s.add_argument("--cli", default="claude")
    s.add_argument("--modell", default="claude-opus-5-6[1m]")
    s.add_argument("--anbieter", default="")
    s.add_argument("--effort", default="high")
    s.add_argument("--profil", default="minimal")
    s.add_argument("--modus", default="schnell")
    unter.add_parser("liste")
    unter.add_parser("abgleich")
    unter.add_parser("browser")
    z = unter.add_parser("schliessen")
    z.add_argument("name")
    a = teil.parse_args()
    if a.aktion == "starten":
        print(starten(a.cli, a.modell, a.anbieter, a.effort, a.profil, a.modus))
    elif a.aktion == "liste":
        print(json.dumps(sitzungen(), ensure_ascii=False, indent=1))
    elif a.aktion == "browser":
        browser_starten()
    elif a.aktion == "abgleich":
        stand = repo_abgleich()
        return 0 if stand["ok"] else 1
    else:
        schliessen(a.name)
    return 0


if __name__ == "__main__":
    sys.exit(main())
