#!/usr/bin/env bash
# startup-checks.sh — Consolidated SessionStart Health Checks
# Event: SessionStart
# Type: command
# Platform: macOS/Linux
#
# CONSOLIDATION (2026-04-12): Vereint 6 einfache SessionStart-Hooks in einer Datei:
#   1. disk-guard        — Speicherplatz pruefen
#   2. path-health-check — PATH auf Orphans und Ghost-Eintraege pruefen
#   3. doctor-lite       — Cloud-MCP, .mcp.json, sequential-thinking
#   5. mcp-auth-check    — MCP-Server-Authentifizierung pruefen
#   6. mirror-check      — Mirror-Ledger ausstehende Eintraege
#   7. hook-paths        — registrierte Hook-Pfade existieren (Poka-Yoke, s. u.)
#   8. mcp-paths         — MCP-Server-Befehle und -Skriptpfade existieren (Poka-Yoke, s. u.)
#
# ROBUSTNESS: Non-critical. Jeder Fehler → weitermachen. Am Ende immer exit 0.

set +e

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
. "$SCRIPT_DIR/hook-log.sh" 2>/dev/null || true

warnings=()
ok_checks=()

# ============================================================
# CHECK 1: Speicherplatz (ehemals disk-guard.sh)
# ============================================================
check_disk_space() {
    if [ "$(uname)" = "Darwin" ]; then
        free_gb=$(df -g / 2>/dev/null | awk 'NR==2 {print $4}')
        usage_pct=$(df / 2>/dev/null | awk 'NR==2 {gsub(/%/,""); print $5}')
    else
        free_gb=$(df -BG / 2>/dev/null | awk 'NR==2 {gsub(/G/,""); print $4}')
        usage_pct=$(df / 2>/dev/null | awk 'NR==2 {gsub(/%/,""); print $5}')
    fi

    if [ -z "$usage_pct" ]; then
        warnings+=("Disk-Check fehlgeschlagen")
        return
    fi

    if [ "$usage_pct" -ge 95 ] 2>/dev/null; then
        warnings+=("Speicherplatz KRITISCH: ${usage_pct}% belegt, nur ${free_gb}GB frei!")
        # Cooldown 2026-05-10: gestufte Eskalation gegen Spam
        #   95-96% → max 1 Eintrag pro Tag (24h)
        #   97-98% → max 1 Eintrag pro 4h
        #   99%+ → bei jedem Lauf
        cooldown_file="$HOME/.claude/.disk-warn-last"
        should_log=1
        if [ "$usage_pct" -lt 99 ] && [ -f "$cooldown_file" ]; then
            now=$(date +%s)
            mtime=$(stat -f %m "$cooldown_file" 2>/dev/null || stat -c %Y "$cooldown_file" 2>/dev/null)
            if [ -n "$mtime" ]; then
                hours_since=$(( (now - mtime) / 3600 ))
                if [ "$usage_pct" -le 96 ] && [ "$hours_since" -lt 24 ]; then should_log=0; fi
                if [ "$usage_pct" -le 98 ] && [ "$usage_pct" -ge 97 ] && [ "$hours_since" -lt 4 ]; then should_log=0; fi
            fi
        fi
        if [ "$should_log" -eq 1 ] && type insert_whiteboard_entry >/dev/null 2>&1; then
            entry="### $(date '+%Y-%m-%d %H:%M') — Hook: startup-checks.sh — Speicherplatz KRITISCH bei ${usage_pct}%"
            insert_whiteboard_entry "Offene Fehler & Probleme" "$entry" 2>/dev/null || true
            echo "$usage_pct" > "$cooldown_file" 2>/dev/null || true
        fi
    elif [ "$usage_pct" -ge 90 ] 2>/dev/null; then
        warnings+=("Speicherplatz bei ${usage_pct}% — ${free_gb}GB frei (Achtung)")
    else
        ok_checks+=("Disk: ${free_gb}GB frei (${usage_pct}%)")
    fi
}

# ============================================================
# CHECK 2: PATH-Gesundheit (ehemals path-health-check.sh)
# ============================================================
check_path_health() {
    local issues=0

    # Check for orphaned Python (pip without python)
    for dir in $(echo "$PATH" | tr ':' '\n' | grep -i python); do
        if [ -f "$dir/pip" ] || [ -f "$dir/pip3" ]; then
            parent=$(dirname "$dir")
            if [ ! -f "$parent/python3" ] && [ ! -f "$parent/python" ]; then
                warnings+=("PATH: ORPHANED PYTHON: $dir hat pip aber kein python")
                issues=$((issues + 1))
            fi
        fi
    done

    if [ "$issues" -eq 0 ]; then
        ok_checks+=("PATH: OK")
    fi
}

# ============================================================
# CHECK 3: Doctor-Lite (ehemals doctor-lite.sh)
# ============================================================
check_doctor_lite() {
    local local_warnings=0
    local claude_json="$HOME/.claude.json"
    if [ -f "$claude_json" ]; then
        # Cloud MCP connectors
        if grep -q '"tengu_claudeai_mcp_connectors": true' "$claude_json" 2>/dev/null; then
            if ! grep -q '"claude\.ai' "$claude_json" 2>/dev/null; then
                warnings+=("Cloud-MCP-Connectoren aktiv und NICHT blockiert (~21K Token)")
                local_warnings=$((local_warnings + 1))
            fi
        fi
        # sequential-thinking
        if grep -q '"sequential-thinking"' "$claude_json" 2>/dev/null; then
            warnings+=("sequential-thinking MCP-Server ist wieder konfiguriert (redundant)")
            local_warnings=$((local_warnings + 1))
        fi
    fi

    # Check .mcp.json for Windows paths on macOS
    local mcp_json="$HOME/.mcp.json"
    if [ -f "$mcp_json" ] && [ "$(uname)" = "Darwin" ]; then
        if grep -q 'C:\\Users\\' "$mcp_json" 2>/dev/null; then
            warnings+=(".mcp.json: Windows-Pfade auf macOS gefunden")
            local_warnings=$((local_warnings + 1))
        fi
    fi

    if [ "$local_warnings" -eq 0 ]; then
        ok_checks+=("Doctor-Lite: OK")
    fi
}

# ============================================================
# CHECK 5: MCP-Auth (DISABLED 2026-04-12)
# ============================================================
# REMOVED: "claude mcp list" spawns orphan MCP server processes on every call.
# This was a root cause of the process leak and session destruction bug.
# See observation #4072: "MCP Server Duplication Root Cause: claude mcp list Spawns Orphans"
check_mcp_auth() {
    ok_checks+=("MCP-Auth: Pruefung deaktiviert (spawnte Orphans)")
}

# ============================================================
# CHECK 6: Mirror-Ledger (ehemals mirror-check.sh)
# ============================================================
check_mirror_ledger() {
    local ledger="$HOME/proggs/claude-code-setup/mirror-ledger.md"
    [ ! -f "$ledger" ] && return

    local platform="macos"
    [ "$(uname)" != "Darwin" ] && platform="linux"

    local pattern="APPLIED: ${platform}/claude-code=PENDING"
    local count
    # grep -c gibt bei 0 Treffern "0" UND exit 1 → "|| echo 0" haengte ein zweites "0"
    # an (count="0\n0") → "[ : integer expression expected". "|| count=0" ergibt EINE Zahl.
    count=$(grep -cF "$pattern" "$ledger" 2>/dev/null) || count=0

    if [ "$count" -gt 0 ]; then
        warnings+=("Mirror-Bridge: $count ausstehende Eintraege von anderen Plattformen")
    fi
}

# ============================================================
# Gemeinsame Python-Helfer fuer CHECK 7 + 8
# ============================================================
# Beide Checks laufen als python3-Skript (kein jq, siehe claude-hooks.md §13.2). Dieser Block
# wird jedem Pruefskript vorangestellt, damit Laden, Pfad-Aufloesung, Fehlerarten und der
# Absturzschutz in beiden Checks gleich sind — und gleich zu den Helfern in startup-checks.ps1.
IFS= read -r -d '' PY_GEMEINSAM <<'PY_GEMEINSAM_EOF' || true
import json
import os
import re
import shutil
import sys
from pathlib import Path

HOME = Path.home()
PROJEKT = Path(os.environ.get('CLAUDE_PROJECT_DIR') or os.getcwd())
WINDOWS = os.name == 'nt'
WIN_PFAD = re.compile(r'^[A-Za-z]:[\\/]')
UNIX_PFAD = re.compile(r'^/(Users|opt|usr|home|Applications|Library)/')


def eindeutig(quellen):
    """Liegt das Projekt im Home-Ordner, waeren Quellen doppelt -> doppelte Meldungen."""
    gesehen, ergebnis = set(), []
    for q in quellen:
        try:
            schluessel = os.path.normcase(str(q.resolve()))
        except OSError:
            schluessel = os.path.normcase(str(q))
        if schluessel not in gesehen:
            gesehen.add(schluessel)
            ergebnis.append(q)
    return ergebnis


def entfalten(pfad):
    """$HOME / ~ / $USERPROFILE / %VAR% / $CLAUDE_PROJECT_DIR aufloesen wie die Shell.
    $HOME nur als ganzes Wort ersetzen, sonst wuerde $HOMEDRIVE zerstoert."""
    p = str(pfad).strip('"\'')
    p = p.replace('${CLAUDE_PROJECT_DIR}', PROJEKT.as_posix()).replace('$CLAUDE_PROJECT_DIR', PROJEKT.as_posix())
    p = re.sub(r'\$\{HOME\}|\$HOME(?!\w)|\$USERPROFILE(?!\w)', lambda m: HOME.as_posix(), p)
    return Path(os.path.expanduser(os.path.expandvars(p)))


def fehlerart(pfad, standard):
    """Fremde Plattform klar benennen - sonst sucht man an der falschen Stelle."""
    if not WINDOWS and WIN_PFAD.match(pfad):
        return 'WINDOWS-Pfad auf dieser Plattform'
    if WINDOWS and UNIX_PFAD.match(pfad):
        return 'macOS/Linux-Pfad auf dieser Plattform'
    return standard


def als_dict(wert):
    return wert if isinstance(wert, dict) else {}


def als_liste(wert):
    if wert is None:
        return []
    return wert if isinstance(wert, list) else [wert]


def laden(quelle):
    """Config-JSON laden: BOM-tolerant (UTF-8 und UTF-16 wie PowerShell), leer = Fehler,
    Wurzel muss ein JSON-Objekt sein."""
    roh = quelle.read_bytes()
    if roh.startswith((b'\xff\xfe', b'\xfe\xff')):
        text = roh.decode('utf-16')
    else:
        text = roh.decode('utf-8-sig')
    daten = json.loads(text)
    if not isinstance(daten, dict):
        raise ValueError('keine JSON-Objekt-Wurzel')
    return daten


def ausfuehren(label, quellen, pruefe_datei, lesefehler):
    """Jede Quelle einzeln pruefen; ein Fehler in einer Datei kostet nie die Funde der anderen."""
    probleme, zaehler = [], [0]
    try:
        for quelle in eindeutig(quellen):
            if not quelle.is_file():
                continue
            try:
                daten = laden(quelle)
            except Exception:
                probleme.append(f"{quelle.name} ist nicht lesbar/valide — {lesefehler}")
                continue
            try:
                pruefe_datei(quelle.name, daten, probleme, zaehler)
            except Exception as e:
                probleme.append(f"{label}-Check: interner Fehler bei {quelle.name} ({type(e).__name__})")
    except Exception as e:
        probleme.append(f"{label}-Check: interner Fehler ({type(e).__name__})")
    for p in probleme:
        print(p)
    print(f"__GEPRUEFT__{zaehler[0]}")
    sys.stdout.flush()
PY_GEMEINSAM_EOF

# Fuehrt ein Pruefskript (stdin) mit PY_GEMEINSAM davor aus und wertet die Ausgabe aus.
# $1 = Name fuer Meldungen, $2 = Text der OK-Zeile. Ein Python-Absturz wird gemeldet, nie verschluckt.
run_py_check() {
    local label="$1" ok_text="$2" out="" rc=0 anzahl=0 funde=0 zeile
    if ! command -v python3 >/dev/null 2>&1; then
        warnings+=("${label}-Check übersprungen: python3 fehlt")
        cat >/dev/null
        return 0
    fi
    out=$({ printf '%s\n' "$PY_GEMEINSAM"; cat; } | PYTHONIOENCODING=utf-8 python3 - 2>/dev/null) || rc=$?
    # Ein abgestuerztes python3 kann beliebigen Text ausgegeben haben -> nur bei rc=0 auswerten.
    [ "$rc" -ne 0 ] && out=""
    while IFS= read -r zeile; do
        case "$zeile" in
            __GEPRUEFT__*) anzahl="${zeile#__GEPRUEFT__}" ;;
            "") ;;
            *) warnings+=("$zeile"); funde=$((funde + 1)) ;;
        esac
    done <<< "$out"
    if [ "$rc" -ne 0 ]; then
        warnings+=("${label}-Check fehlgeschlagen (python3 rc=$rc)")
    elif [ "$funde" -eq 0 ] && [ "$anzahl" -gt 0 ] 2>/dev/null; then
        ok_checks+=("${ok_text}: $anzahl/$anzahl vorhanden")
    fi
    return 0
}

# ============================================================
# CHECK 7: Hook-Pfade existieren (Poka-Yoke, 2026-08-26)
# ============================================================
# Ausloeser: In proggs/.claude/settings.json stand ein PreToolUse-Hook mit dem
# WINDOWS-Pfad "C:/Users/barwa/...". Auf macOS existiert der nicht -> pwsh brach
# mit rc=64 ab und schrieb 976 Zeichen Nicht-JSON auf stdout — bei JEDEM einzelnen
# Bash-Aufruf. Das ist der Almanach-Fall bugs/claude-tooling/claude-hooks.md §16.5.
# Niemand hat es gemeldet, weil kein Mechanismus die registrierten Pfade prueft.
# Dieser Check macht genau das: er faengt die ganze Fehlerklasse ab, nicht nur den Fall.
# Funktional identisch zu Check-HookPaths in startup-checks.ps1.
check_hook_paths() {
    run_py_check "Hook-Pfad" "Hook-Pfade" <<'HOOKPATHS_PY'
# Alle Settings-Dateien, aus denen Claude Code Hooks laedt.
QUELLEN = [
    HOME / '.claude' / 'settings.json',
    HOME / '.claude' / 'settings.local.json',
    PROJEKT / '.claude' / 'settings.json',
    PROJEKT / '.claude' / 'settings.local.json',
]

# Dateiendungen, die auf ein Hook-Skript hindeuten.
SKRIPT = re.compile(r'[^\s"\']+\.(?:sh|ps1|py|ts|js|cjs|mjs)\b')


def pruefe(name, daten, probleme, zaehler):
    for event, gruppen in als_dict(daten.get('hooks')).items():
        for gruppe in als_liste(gruppen):
            for hook in als_liste(als_dict(gruppe).get('hooks')):
                hook = als_dict(hook)
                cmd = str(hook.get('command') or '')
                teile = [cmd] + [str(a) for a in als_liste(hook.get('args'))]
                # Enthaelt der Command eine Plattform-Weiche (uname), ist der Zweig der
                # ANDEREN Plattform hier absichtlich tot — das ist kein Fehler, sondern
                # genau die richtige Loesung fuer eine geteilte settings.json im Repo.
                weiche = 'uname' in cmd
                for teil in teile:
                    for treffer in SKRIPT.findall(teil):
                        if weiche and bool(WIN_PFAD.match(treffer)) != WINDOWS:
                            continue
                        zaehler[0] += 1
                        if entfalten(treffer).exists():
                            continue
                        probleme.append(f"Hook-Pfad tot ({event}, {name}): {treffer} — "
                                        f"{fehlerart(treffer, 'Datei fehlt')}")


ausfuehren('Hook-Pfad', QUELLEN, pruefe, 'eine kaputte Settings-Datei killt ALLE Hooks still')
HOOKPATHS_PY
    return 0
}

# ============================================================
# CHECK 8: MCP-Pfade existieren (Poka-Yoke, 2026-12-11)
# ============================================================
# Ausloeser: In claude_desktop_config.json stand ein MCP-Server (elgato), dessen
# node-Skript laengst deinstalliert war. Folge bei JEDEM Session-Start: "An MCP server
# did not start" — ohne Hinweis, WELCHE Datei den toten Eintrag traegt. Dieser Check
# liest alle MCP-Quellen (Claude Code UND Desktop-App), prueft Befehl + Skript-Argumente
# auf Existenz und nennt Server, Quelldatei und Pfad. Almanach bugs/claude-tooling/mcp-server.md §5.8.
# Funktional identisch zu Check-McpPaths in startup-checks.ps1.
check_mcp_paths() {
    run_py_check "MCP-Pfad" "MCP-Pfade" <<'MCPPATHS_PY'
# Alle Dateien, aus denen Claude Code bzw. die Desktop-App MCP-Server laedt.
QUELLEN = [
    HOME / '.claude.json',
    HOME / '.claude' / 'settings.json',
    HOME / '.mcp.json',
    PROJEKT / '.mcp.json',
]
if sys.platform == 'darwin':
    QUELLEN.append(HOME / 'Library' / 'Application Support' / 'Claude' / 'claude_desktop_config.json')
elif WINDOWS:
    if os.environ.get('APPDATA'):
        QUELLEN.append(Path(os.environ['APPDATA']) / 'Claude' / 'claude_desktop_config.json')
else:
    QUELLEN.append(HOME / '.config' / 'Claude' / 'claude_desktop_config.json')

# Argumente, die wie ein Dateipfad aussehen. Ein fuehrender "/" zaehlt nur mit mindestens zwei
# Segmenten, sonst waere der Windows-Schalter "/c" (cmd /c npx ...) ein vermeintlicher Pfad.
PFAD_ARG = re.compile(r'^(?:[A-Za-z]:[\\/]|/[^/\s]+/|~[\\/]|\$\{HOME\}|\$HOME(?!\w)|\$USERPROFILE(?!\w)|%[A-Za-z_]+%)')
BEFEHL_FEHLT = 'Befehl nicht gefunden (weder Datei noch im PATH)'


def befehl_vorhanden(cmd):
    """Pfad -> Datei muss existieren; sonst/zusaetzlich PATH-Suche.
    Windows haengt fehlende Endungen (.exe/.cmd) selbst an -> which als zweite Chance."""
    ziel = entfalten(cmd)
    if re.search(r'[\\/]', cmd) and ziel.is_file():
        return True
    return shutil.which(str(ziel)) is not None


def pruefe(name, daten, probleme, zaehler):
    # Server einsammeln: global (mcpServers) + projektweise (.claude.json: projects.*.mcpServers)
    server = dict(als_dict(daten.get('mcpServers')))
    for projekt, pdaten in als_dict(daten.get('projects')).items():
        for sname, s in als_dict(als_dict(pdaten).get('mcpServers')).items():
            server[f"{sname} [Projekt {projekt}]"] = s
    for sname, s in server.items():
        s = als_dict(s)
        cmd = str(s.get('command') or '').strip()
        if not cmd:
            continue  # http/sse-Server: kein lokaler Pfad
        zaehler[0] += 1
        if not befehl_vorhanden(cmd):
            probleme.append(f"MCP-Pfad tot ({sname}, {name}): Befehl '{cmd}' — {fehlerart(cmd, BEFEHL_FEHLT)}")
        for a in als_liste(s.get('args')):
            arg = str(a)
            if not PFAD_ARG.match(arg):
                continue
            zaehler[0] += 1
            if entfalten(arg).exists():
                continue
            probleme.append(f"MCP-Pfad tot ({sname}, {name}): {arg} — {fehlerart(arg, 'Datei fehlt')}")


ausfuehren('MCP-Pfad', QUELLEN, pruefe, 'MCP-Server daraus werden still ignoriert')
MCPPATHS_PY
    return 0
}

# ============================================================
# MAIN: Alle Checks ausfuehren
# ============================================================

# Reihenfolge: Schnelle lokale Checks zuerst, langsamer externer Check (MCP-Auth) zuletzt.
check_disk_space
check_path_health
check_doctor_lite
check_mirror_ledger
check_hook_paths
check_mcp_paths
check_mcp_auth  # LETZTER Check — ruft claude mcp list auf (kann bis zu 5s dauern)

# ============================================================
# OUTPUT: Kompakte Zusammenfassung
# ============================================================

if [ "${#warnings[@]}" -gt 0 ]; then
    echo "Startup-Checks: ${#warnings[@]} Problem(e):"
    for w in "${warnings[@]}"; do
        echo "  ! $w"
    done
fi

if [ "${#warnings[@]}" -eq 0 ] && [ "${#ok_checks[@]}" -gt 0 ]; then
    echo "Startup-Checks: Alle OK (${#ok_checks[@]} Pruefungen bestanden)"
fi

exit 0
