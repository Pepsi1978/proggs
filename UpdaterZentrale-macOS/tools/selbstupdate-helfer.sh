#!/bin/bash
# selbstupdate-helfer.sh — zweiter Teil des Selbst-Updates (Gegenstueck zu selbstupdate-helfer.ps1).
#
# Aufruf (nur durch update-zentrale.sh):  selbstupdate-helfer.sh <neue .app> <Ziel in /Applications> [<PID>]
#   PID gesetzt: die App beendet sich selbst; gewartet wird auf genau diesen Prozess (hoechstens 60 s,
#                danach wird sie gebeten, sich zu beenden).
#   PID leer:    laeuft die App, wird sie nach einer Sekunde gebeten, sich zu beenden.
# Reagiert sie nicht (etwa weil ein Ja/Nein-Fenster offen ist), wird sie beendet: Am 29.11.2026 wurde die
# neue Fassung unter der laufenden App eingespielt, und `open` holte nur die alte wieder nach vorn.
# Danach: neue Fassung nach /Applications legen und starten. Schlaegt das fehl, startet die
# bisherige Fassung wieder. Jeder Schritt steht mit Uhrzeit in der Ausgabe (-> Protokolldatei).
# Exit 0 nur, wenn die neue Fassung eingespielt ist und laeuft.
set -u

NEU="$1"
ZIEL="$2"
PID="${3:-}"
BUNDLE_ID="de.frank.UpdaterZentrale"
PROZESS="UpdaterZentrale"

log() { echo "$(date '+%d.%m.%Y %H:%M:%S')  $*"; }
laeuft() {
    if [ -n "$PID" ]; then kill -0 "$PID" 2>/dev/null; else pgrep -x "$PROZESS" >/dev/null 2>&1; fi
}

log "Selbst-Update: neue Fassung $NEU, Ziel $ZIEL, Prozessnummer ${PID:-(keine)}"

if [ -z "$PID" ] && laeuft; then
    sleep 1
    log "Kein Aufruf aus der App – bitte die App, sich zu beenden."
    osascript -e "tell application id \"$BUNDLE_ID\" to quit" >/dev/null 2>&1 || true
fi

for _ in $(seq 1 120); do laeuft || break; sleep 0.5; done
if laeuft; then
    log "Die App läuft nach 60 s noch – bitte sie, sich zu beenden."
    osascript -e "tell application id \"$BUNDLE_ID\" to quit" >/dev/null 2>&1 || true
    for _ in $(seq 1 60); do laeuft || break; sleep 0.5; done
fi
if laeuft; then
    log "Die App reagiert nicht – sie wird beendet."
    if [ -n "$PID" ]; then kill "$PID" 2>/dev/null; else pkill -x "$PROZESS" 2>/dev/null; fi
    for _ in $(seq 1 10); do laeuft || break; sleep 0.5; done
    if laeuft; then
        if [ -n "$PID" ]; then kill -9 "$PID" 2>/dev/null; else pkill -9 -x "$PROZESS" 2>/dev/null; fi
        sleep 1
    fi
fi

# Erst daneben ablegen, dann tauschen: Die alte Fassung wird nur zur Seite gelegt, bis die neue an ihrem Platz ist.
TMP_ZIEL="$ZIEL.neu"
ALT_ZIEL="$ZIEL.alt"
version() { /usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$1/Contents/Info.plist" 2>/dev/null; }
# Ein frueherer Tausch brach genau dazwischen ab: Die beiseitegelegte Fassung ist dann die einzige.
[ ! -e "$ZIEL" ] && [ -e "$ALT_ZIEL" ] && mv "$ALT_ZIEL" "$ZIEL"
rm -rf "$TMP_ZIEL" "$ALT_ZIEL"
EINGESPIELT=0
if ditto "$NEU" "$TMP_ZIEL" && { [ ! -e "$ZIEL" ] || mv "$ZIEL" "$ALT_ZIEL"; }; then
    if mv "$TMP_ZIEL" "$ZIEL"; then EINGESPIELT=1; elif [ -e "$ALT_ZIEL" ]; then mv "$ALT_ZIEL" "$ZIEL"; fi
fi
if [ "$EINGESPIELT" = 1 ]; then
    log "Eingespielt: $ZIEL ($(version "$ZIEL"))"
    # Gebauten Commit fuer die Pruefung ablegen (update-zentrale.sh --quelle), erst jetzt: vorher liefe noch die alte Fassung.
    if [ -f "$(dirname "$NEU")/quelle-commit.txt" ]; then
        mkdir -p "$HOME/Library/Application Support/UpdaterZentrale"
        cp "$(dirname "$NEU")/quelle-commit.txt" "$HOME/Library/Application Support/UpdaterZentrale/quelle-commit.txt" || true
    else
        # Ohne Abzug gebaut: ein alter Eintrag waere veraltet.
        rm -f "$HOME/Library/Application Support/UpdaterZentrale/quelle-commit.txt"
    fi
    rm -rf "$ALT_ZIEL" "$(dirname "$NEU")"
else
    log "FEHLER: Die neue Fassung ließ sich nicht nach /Applications legen – die bisherige Fassung startet wieder."
    rm -rf "$TMP_ZIEL"
fi

# `open` direkt nach dem Ende der alten Instanz scheitert gelegentlich: bis zu dreimal, und nur ein laufender Prozess zaehlt.
GESTARTET=0
for _ in 1 2 3; do
    open "$ZIEL" 2>&1
    for _ in $(seq 1 20); do
        if pgrep -x "$PROZESS" >/dev/null 2>&1; then GESTARTET=1; break; fi
        sleep 0.5
    done
    [ "$GESTARTET" = 1 ] && break
done
if [ "$GESTARTET" = 1 ]; then log "Gestartet: $ZIEL"; else log "FEHLER: $ZIEL ließ sich nicht starten."; fi
[ "$EINGESPIELT" = 1 ] && [ "$GESTARTET" = 1 ]
