#!/bin/bash
# Version 1.5.0 - 11.12.2026, 14:53 Uhr
#
# macOS-Pendant zu rebuild-overlay.ps1: baut ein Voice-Overlay sauber neu und
# startet es neu — in EINEM Schritt, inklusive Verifikation, dass hinterher
# wirklich die FRISCH GEBAUTE Version laeuft.
#
# Warum ein eigenes Skript und nicht "einfach build.sh":
#   * build.sh haelt der Aufnahme-Schutz an, solange eine ALTE App laeuft, die
#     den /deployment/prepare-Endpunkt noch nicht kennt — dann wartet er
#     fail-closed bis zum Timeout. Hier wird das erkannt und sauber aufgeloest.
#   * build.sh startet die App nicht neu; ohne Neustart laeuft nach dem Build
#     weiter der ALTE Code, und man haelt eine Aenderung faelschlich fuer wirkungslos.
#   * Es fehlte die Verifikation "laeuft jetzt wirklich der neue Build?".
#   * Beide Apps haengen an einem LaunchAgent mit KeepAlive: ein blosses
#     Beenden ist wirkungslos, der Agent startet sie binnen Sekunden neu
#     (macOS-Fassung der "Respawn-Falle" aus rebuild-overlay.ps1).
#
# Nutzung:
#   bash rebuild-overlay.sh TVO        # nur TerminalVoiceOverlay
#   bash rebuild-overlay.sh Both       # seit 11.12.2026 dasselbe wie TVO
#   bash rebuild-overlay.sh CVO        # CVO stilllegen (Autostart weg, App beenden), baut nichts
#   bash rebuild-overlay.sh TVO --no-start   # nur beenden + bauen
#
# Freigabe per Klick (wie rebuild-overlay.ps1): Vor JEDEM Update erscheint ein Ja/Nein-Fenster.
# Erst nach "Ja" wird beendet, gebaut und gestartet. "Nein" oder kein Klick binnen
# OVERLAY_UPDATE_DIALOG_TIMEOUT Sekunden (Vorgabe 240) -> nichts passiert.
# Rueckmeldung: OVERLAY_UPDATE_STATUS=cancelled | no-answer.
# Es gibt BEWUSST keinen Schalter, der die Rueckfrage ueberspringt: das Update ist immer an den
# Klick auf "Ja" gebunden (Vorgabe des Benutzers, 21.09.2026).

set -uo pipefail

REPO_ROOT="$(cd "$(dirname "$0")" && pwd)"

TARGET="${1:-}"
NO_START=0
for a in "${@:2}"; do
    case "$a" in
        --no-start) NO_START=1 ;;
    esac
done
DIALOG_TIMEOUT="${OVERLAY_UPDATE_DIALOG_TIMEOUT:-240}"

usage() {
    echo "Nutzung: bash rebuild-overlay.sh {TVO|Both} [--no-start]  (CVO = nur stilllegen)" >&2
    exit 2
}
[[ -z "$TARGET" ]] && usage

# ── Overlay-Konfiguration (eine Quelle der Wahrheit) ────────────────────────
overlay_config() {
    case "$1" in
        TVO)
            NAME="TerminalVoiceOverlay"
            LABEL="Terminal"
            FOLDER="$REPO_ROOT/TerminalVoiceOverlay-macOS"
            PORT=5723
            AGENT="com.frank.terminalvoiceoverlay"
            ;;
        CVO)
            NAME="ClaudeCodexVoiceOverlay"
            LABEL="Claude/Codex"
            FOLDER="$REPO_ROOT/ClaudeCodexVoiceOverlay-macOS"
            PORT=5724
            AGENT="com.frank.claudecodexvoiceoverlay"
            ;;
        *) return 1 ;;
    esac
    APP="$FOLDER/build/$NAME.app"
    BIN="$APP/Contents/MacOS/$NAME"
}

step() { echo "  -> $*"; }
head_() { echo; echo "=== $* ==="; }
ok()   { echo "  OK: $*"; }
warn() { echo "  ! $*"; }
err()  { echo "  ! $*" >&2; }

# Laeuft gerade eine Aufnahme/Transkription? Wenn der Endpunkt antwortet, wird
# gewartet; antwortet er GAR NICHT (alte Version ohne Endpunkt), wird das
# einmal gemeldet und weitergemacht — sonst blockiert genau die alte Version
# ewig ihren eigenen Austausch.
wait_until_idle() {
    local name="$1" port="$2"
    pgrep -x "$name" >/dev/null 2>&1 || { step "$name laeuft nicht — kein Aufnahme-Schutz noetig."; return 0; }

    local deadline=$((SECONDS + 300)) announced=0
    while (( SECONDS < deadline )); do
        local response
        if response="$(curl --fail --silent --max-time 2 -X POST "http://127.0.0.1:${port}/deployment/prepare" 2>/dev/null)"; then
            if [[ "$response" == *'"ready":true'* ]]; then
                ok "Aufnahme-Schutz reserviert — $name ist idle."
                return 0
            fi
            if (( announced == 0 )); then
                step "$name nimmt gerade auf oder fuegt Text ein — warte..."
                announced=1
            fi
        else
            warn "$name antwortet nicht auf den Aufnahme-Status (alte Version ohne Endpunkt)."
            warn "Es laeuft nachweislich keine pruefbare Aufnahme — der Austausch wird fortgesetzt."
            return 0
        fi
        sleep 0.5
    done
    err "$name hat den Aufnahme-Schutz nach 300s nicht freigegeben — Abbruch."
    return 1
}

# Haelt den LaunchAgent an. OHNE das ist jedes Beenden zwecklos: der Agent hat
# KeepAlive und startet die App binnen Sekunden neu (macOS-Pendant zur
# "Respawn-Falle", die rebuild-overlay.ps1 ueber die geplante Aufgabe loest).
# `bootout` entlaedt den Agent komplett; die plist-Datei bleibt unangetastet,
# start_overlay laedt ihn danach wieder.
stop_launch_agent() {
    local label="$1"
    [[ -z "$label" ]] && return 0
    launchctl list "$label" >/dev/null 2>&1 || return 0
    step "Halte LaunchAgent '$label' an (sonst startet er die App sofort neu)..."
    launchctl bootout "gui/$(id -u)/$label" 2>/dev/null
    for _ in $(seq 1 20); do
        launchctl list "$label" >/dev/null 2>&1 || return 0
        sleep 0.25
    done
    warn "LaunchAgent '$label' liess sich nicht entladen — Neustart koennte dazwischenfunken."
}

# Laedt den LaunchAgent wieder — die App startet dadurch automatisch (RunAtLoad).
start_launch_agent() {
    local label="$1"
    [[ -z "$label" ]] && return 1
    local plist="$HOME/Library/LaunchAgents/$label.plist"
    [[ -f "$plist" ]] || { warn "LaunchAgent-Datei fehlt: $plist"; return 1; }
    launchctl bootstrap "gui/$(id -u)" "$plist" 2>/dev/null
    step "LaunchAgent '$label' wieder geladen (startet die App)."
    return 0
}

# Beendet alle Prozesse der App. Erst freundlich (TERM), dann hart (KILL).
# Der LaunchAgent muss VORHER angehalten sein, sonst ist das wirkungslos.
stop_overlay() {
    local name="$1"
    pgrep -x "$name" >/dev/null 2>&1 || { step "$name laeuft bereits nicht."; return 0; }
    step "Beende $name..."
    pkill -x "$name" 2>/dev/null
    for _ in $(seq 1 20); do
        pgrep -x "$name" >/dev/null 2>&1 || { ok "$name beendet."; return 0; }
        sleep 0.25
    done
    warn "$name reagiert nicht auf TERM — erzwinge Beenden."
    pkill -9 -x "$name" 2>/dev/null
    sleep 1
    if pgrep -x "$name" >/dev/null 2>&1; then
        err "$name laesst sich nicht beenden."
        return 1
    fi
    ok "$name beendet (erzwungen)."
}

# Vergleicht die Version im gebauten Bundle mit der Info.plist der Quelle —
# faengt den Fall ab, dass der Build in Wahrheit gar nicht durchlief und ein
# altes Bundle liegen blieb.
verify_artifact() {
    local app="$1" folder="$2" name="$3"
    local src_plist="$folder/$name/Info.plist"
    local built_plist="$app/Contents/Info.plist"
    [[ -f "$built_plist" ]] || { err "Gebautes Bundle fehlt: $built_plist"; return 1; }
    local expected actual
    expected="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$src_plist" 2>/dev/null)"
    actual="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$built_plist" 2>/dev/null)"
    if [[ "$expected" != "$actual" ]]; then
        err "Build-Artefakt passt nicht zur Quelle: erwartet $expected, gefunden $actual."
        return 1
    fi
    ok "Build-Artefakt verifiziert (Version $actual)."
}

# Verifiziert NACH dem Neustart, dass die LAUFENDE Instanz die FRISCH GEBAUTE ist.
# Kernsignal wie unter Windows: ein Prozess, der VOR dem neuen Build gestartet
# wurde, kann unmoeglich den neuen Code ausfuehren. Deshalb Start-Zeit gegen
# Bau-Zeit pruefen — die Datei-Version auf der Platte wuerde einen alten,
# ueberlebenden Prozess faelschlich als "neu" melden.
verify_running_fresh() {
    local name="$1" bin="$2" port="$3"
    local build_epoch
    build_epoch="$(stat -f %m "$bin")"

    local deadline=$((SECONDS + 120)) announced=0
    while (( SECONDS < deadline )); do
        local pids
        pids="$(pgrep -x "$name" 2>/dev/null)"
        if [[ -n "$pids" ]]; then
            # Aeltester laufender Prozess: liegt sein Start VOR dem Build,
            # ueberlebt hier eine alte Instanz.
            local stale=0
            for pid in $pids; do
                local lstart
                lstart="$(ps -o lstart= -p "$pid" 2>/dev/null)"
                [[ -z "$lstart" ]] && continue
                local pstart
                pstart="$(date -j -f "%a %b %d %T %Y" "$lstart" +%s 2>/dev/null)"
                [[ -z "$pstart" ]] && continue
                if (( pstart < build_epoch - 2 )); then stale=1; fi
            done
            if (( stale == 1 )); then
                echo "STALE"
                return 1
            fi
            # Prozess ist neu — jetzt noch abwarten, bis er wirklich bedienbar
            # ist (der Status-Port antwortet erst nach der Initialisierung).
            if curl --fail --silent --max-time 2 "http://127.0.0.1:${port}/recording/status" >/dev/null 2>&1; then
                return 0
            fi
            if (( announced == 0 )); then
                step "$name initialisiert noch; warte auf Port $port..."
                announced=1
            fi
        fi
        sleep 1
    done
    echo "TIMEOUT"
    return 1
}

rebuild_one() {
    local t="$1"
    overlay_config "$t" || { err "Unbekanntes Ziel: $t"; return 1; }
    head_ "$t  ($NAME -> $LABEL)"

    [[ -d "$FOLDER" ]] || { err "Ordner fehlt: $FOLDER"; return 1; }

    # Schritt 1: Datenverlust-Schutz + Prozesse beenden.
    step 'Schritt 1/3: Aufnahme-Schutz pruefen und Prozesse beenden...'
    wait_until_idle "$NAME" "$PORT" || return 1
    stop_launch_agent "$AGENT"
    stop_overlay "$NAME" || return 1

    # Schritt 2: bauen. build.sh reserviert selbst nochmal — mit beendeter App
    # ist das ein No-Op und laeuft sofort durch.
    step 'Schritt 2/3: bauen (dauert ~1-2 Min)...'
    if ! ( cd "$FOLDER" && bash build.sh ); then
        err "Build FEHLGESCHLAGEN fuer $t — Neustart uebersprungen."
        return 1
    fi
    verify_artifact "$APP" "$FOLDER" "$NAME" || return 1

    if (( NO_START == 1 )); then
        step "Schritt 3/3: --no-start gesetzt -> kein Neustart."
        warn "Der LaunchAgent '$AGENT' bleibt entladen — $NAME startet auch beim"
        warn "naechsten Anmelden NICHT, bis du ihn laedst:"
        warn "  launchctl bootstrap gui/\$(id -u) ~/Library/LaunchAgents/$AGENT.plist"
        return 0
    fi

    # Schritt 3: neu starten + verifizieren, dass die NEUE Version laeuft.
    step 'Schritt 3/3: neu starten und verifizieren...'
    local attempt result
    for attempt in 1 2; do
        # Bevorzugt ueber den LaunchAgent starten — genau so startet die App
        # auch beim Anmelden, und der KeepAlive-Schutz ist danach wieder aktiv.
        start_launch_agent "$AGENT" || open "$APP"
        result="$(verify_running_fresh "$NAME" "$BIN" "$PORT")" && {
            local ver
            ver="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$APP/Contents/Info.plist" 2>/dev/null)"
            ok "$t laeuft wieder (NEUE Version $ver VERIFIZIERT, Port $PORT)."
            return 0
        }
        case "$result" in
            STALE)   err "$t: ALTE Version laeuft noch — beende alles und starte erneut (Versuch $attempt/2)." ;;
            TIMEOUT) warn "$t lieferte keinen gueltigen Status auf Port $PORT (Versuch $attempt/2)." ;;
        esac
        stop_launch_agent "$AGENT"
        stop_overlay "$NAME"
        sleep 2
    done
    err "$t: Konnte NICHT verifizieren, dass die NEUE Version laeuft — bitte manuell pruefen."
    return 1
}

case "$TARGET" in
    # CVO was retired on 11.12.2026 (Frank only uses TVO via the CLI): never build or start it again.
    TVO|Both) TARGETS=("TVO") ;;
    CVO)
        # One-shot decommission (idempotent): unload the KeepAlive agent, park its plist outside
        # LaunchAgents so it never loads again at login, then quit the app. Never builds anything.
        head_ "CVO stilllegen (entfernt am 11.12.2026, nur noch TVO im Einsatz)"
        overlay_config CVO
        stop_launch_agent "$AGENT"
        CVO_PLIST="$HOME/Library/LaunchAgents/$AGENT.plist"
        if [[ -f "$CVO_PLIST" ]]; then
            mkdir -p "$HOME/Library/LaunchAgents-disabled"
            mv -f "$CVO_PLIST" "$HOME/Library/LaunchAgents-disabled/" && ok "Autostart entfernt (plist nach ~/Library/LaunchAgents-disabled verschoben)."
        else
            step "Kein CVO-Autostart vorhanden."
        fi
        stop_overlay "$NAME" || { echo "OVERLAY_UPDATE_STATUS=failed (CVO laesst sich nicht beenden)"; exit 1; }
        echo "OVERLAY_UPDATE_STATUS=removed (CVO stillgelegt, nichts gebaut)"
        exit 0 ;;
    *)       usage ;;
esac

# Ohne Freigabe per Klick passiert nichts: kein Beenden, kein Build, kein Start.
{
    NAMES=""
    for t in "${TARGETS[@]}"; do
        overlay_config "$t" || continue
        NAMES+="• $NAME ($t, $LABEL)"$'\n'
    done
    FRAGE="Folgende Voice-Overlays werden beendet, neu gebaut und neu gestartet:

${NAMES}
Laufende Aufnahmen werden vorher abgewartet. Jetzt aktualisieren?"
    ANTWORT=$(osascript - "$FRAGE" "$DIALOG_TIMEOUT" <<'AS' 2>/dev/null || echo "Nein"
on run argv
    -- Ohne eigenes Zeitlimit bricht der AppleEvent nach 120 s mit -1712 ab, lange vor "giving up after".
    with timeout of (((item 2 of argv) as integer) + 60) seconds
        tell application "System Events"
            activate
            set r to display dialog (item 1 of argv) with title "Voice-Overlay aktualisieren" buttons {"Nein", "Ja"} default button "Nein" with icon caution giving up after ((item 2 of argv) as integer)
        end tell
    end timeout
    if gave up of r then return "TIMEOUT"
    return button returned of r
end run
AS
)
    case "$ANTWORT" in
        Ja) echo "OVERLAY_UPDATE_INFO=Update per Klick freigegeben." ;;
        TIMEOUT) echo "OVERLAY_UPDATE_STATUS=no-answer (kein Klick innerhalb von $DIALOG_TIMEOUT Sekunden -- nichts geaendert)"; exit 0 ;;
        *) echo "OVERLAY_UPDATE_STATUS=cancelled (nichts geaendert)"; exit 0 ;;
    esac
}

FAILED=()
for t in "${TARGETS[@]}"; do
    rebuild_one "$t" || FAILED+=("$t")
done

echo
if (( ${#FAILED[@]} == 0 )); then
    echo "Fertig — alle Ziele (${TARGETS[*]}) erfolgreich."
    exit 0
else
    echo "Fertig mit Problemen bei: ${FAILED[*]}" >&2
    exit 1
fi
