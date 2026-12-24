#!/bin/bash
# update-zentrale.sh — Selbst-Update der Updater-Zentrale macOS.
#
# Die Rueckfrage stellt die App selbst (leeres statusPraefix im Katalog), bevor sie dieses Skript
# startet. Kommt der Start von aussen und die App laeuft, fragt das Skript selbst. Ablauf (wie update-zentrale.ps1 unter Windows seit 1.3.40):
#   1. bauen (build.sh) — die laufende App bleibt dabei unberuehrt,
#   2. einen abgekoppelten Helfer starten (tools/selbstupdate-helfer.sh). Kam das Update aus der App,
#      uebergibt sie ihre Prozessnummer (--app-pid): sie schreibt Protokoll und Verlauf fertig und
#      beendet sich danach selbst; der Helfer wartet nur auf das Ende genau dieses Prozesses
#      (hoechstens 60 s), legt erst DANN die neue Fassung nach /Applications und startet sie. Kam es
#      von aussen, schliesst er die App nach einer Sekunde selbst.
#      Erst nach dem Ende kopieren, damit die neue Fassung das Update bei ihrem Start nachweislich
#      bestaetigen kann (der Stand vor dem Ende ist noch der alte).
#   3. Schlaegt das Kopieren fehl, startet der Helfer die bisherige Fassung wieder und schreibt das
#      ins Protokoll ~/Library/Logs/UpdaterZentrale-selbstupdate.log.
#
# Letzte Statuszeile (wie unter Windows): UPDATEZENTRALE_UPDATE_STATUS=started|cancelled|no-answer|failed.
# Von aussen gestartet wartet das Skript auf den Helfer: "started" heisst dann, dass die neue Fassung
# eingespielt ist und laeuft. Aus der App heisst es nur, dass der Helfer uebernommen hat.
#
# --quelle: der zu bauende Commit (Vorgabe HEAD). Die App gibt origin/main mit, wenn fremde Arbeit im
# geteilten Checkout das Vorspulen blockiert (ungeloeste Konflikte, ueberlappende Aenderungen): gebaut wird
# dann direkt aus Git, der Arbeitsbaum bleibt unberuehrt. Der Helfer legt den gebauten Commit nach
# ~/Library/Application Support/UpdaterZentrale/quelle-commit.txt (Windows 1.3.173).
#
# Aufruf:  bash ~/proggs/UpdaterZentrale-macOS/update-zentrale.sh [--app-pid <PID>] [--quelle <commit>]
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_NAME="Updater-Zentrale macOS"
BUILD_APP="$PROJECT_DIR/build/$APP_NAME.app"
INSTALLED_APP="/Applications/$APP_NAME.app"
PROZESS="UpdaterZentrale"   # genauer Name (pgrep -x): pgrep -f traefe auch jede Shell, die den Pfad nur nennt
LOG="$HOME/Library/Logs/UpdaterZentrale-selbstupdate.log"

APP_PID=""
QUELLE="HEAD"
while [ $# -gt 0 ]; do
    case "$1" in
        --app-pid) APP_PID="${2:-}"; shift 2 ;;
        --quelle) QUELLE="${2:-HEAD}"; shift 2 ;;
        *) echo "Unbekannte Option: $1" >&2; exit 2 ;;
    esac
done

# Started from outside (a repair session) while the app runs: the app cannot ask, and closing it would
# abort a running update. Same question as update-zentrale.ps1; without an answer nothing happens.
if [ -z "$APP_PID" ] && pgrep -x "$PROZESS" >/dev/null 2>&1; then
    ANTWORT=$(osascript -e 'display dialog "Die Updater-Zentrale wird jetzt neu gebaut, geschlossen und in der neuen Fassung gestartet. Ein dort gerade laufendes Update wird dabei abgebrochen, also erst bestätigen, wenn dort nichts mehr läuft.

Jetzt aktualisieren?" with title "Updater-Zentrale aktualisieren" buttons {"Nein", "Ja"} default button "Nein" giving up after 240' 2>/dev/null || true)
    case "$ANTWORT" in
        *"button returned:Ja"*) ;;
        *"gave up:true"*) echo "UPDATEZENTRALE_UPDATE_STATUS=no-answer"; exit 0 ;;
        *) echo "UPDATEZENTRALE_UPDATE_STATUS=cancelled"; exit 0 ;;
    esac
fi

# Aus dem committeten Stand (HEAD) bauen, nie aus der Arbeitskopie: parallele Sitzungen lassen dort
# halbfertige, nicht committete Aenderungen liegen, die nicht kompilieren (Windows 08.12.2026).
# Almanach: bugs/bug-cases/2026-12-08-updatezentrale-selbstupdate-baut-fremde-arbeitskopie.md. Scheitert der Abzug, wird die Arbeitskopie gebaut.
BAU_DIR="$PROJECT_DIR"
SNAPSHOT=""
QUELL_SHA=""
ABZUG_OK=0
if REPO_DIR="$(git -C "$PROJECT_DIR" rev-parse --show-toplevel 2>/dev/null)"; then
    RELATIV="$(git -C "$PROJECT_DIR" rev-parse --show-prefix)"; RELATIV="${RELATIV%/}"
    QUELL_SHA="$(git -C "$REPO_DIR" rev-parse --verify --quiet "$QUELLE^{commit}" || true)"
    OFFEN="$(git -C "$REPO_DIR" status --porcelain -- "$RELATIV" || true)"
    if [ -n "$OFFEN" ]; then
        echo "Nicht committete Aenderungen in $RELATIV werden fuer den Bau ignoriert (gebaut wird $QUELLE):"
        echo "$OFFEN" | sed 's/^/  /'
    fi
    SNAPSHOT="$(mktemp -d "${TMPDIR:-/tmp}/updaterzentrale-quelle.XXXXXX")"
    # Auch bei einem fehlgeschlagenen Bau (set -e) den Abzug wieder entfernen.
    trap 'if [ -n "$SNAPSHOT" ]; then rm -rf "$SNAPSHOT"; fi' EXIT
    if [ -n "$QUELL_SHA" ] && git -C "$REPO_DIR" archive --format=tar "$QUELL_SHA" -- "$RELATIV" | tar -xf - -C "$SNAPSHOT" \
        && [ -f "$SNAPSHOT/$RELATIV/build.sh" ]; then
        BAU_DIR="$SNAPSHOT/$RELATIV"
        echo "Baue den committeten Stand ${QUELL_SHA:0:9} ($QUELLE)."
        ABZUG_OK=1
    elif [ -n "$OFFEN" ] || [ "$QUELLE" != "HEAD" ]; then
        # Mit offenen Aenderungen waere die Arbeitskopie genau der Fehler, den der Abzug verhindert; ein
        # ausdruecklich verlangter Commit darf nie still durch die Arbeitskopie ersetzt werden.
        echo "Abzug von $QUELLE fehlgeschlagen, und die Arbeitskopie ist nicht dieser Stand -- kein Bau." >&2
        exit 1
    else
        echo "Abzug von HEAD fehlgeschlagen -- die Arbeitskopie ist sauber und wird gebaut."
    fi
fi
BUILD_APP="$BAU_DIR/build/$APP_NAME.app"

bash "$BAU_DIR/build.sh"
[ -x "$BUILD_APP/Contents/MacOS/UpdaterZentrale" ] || { echo "Build ohne Programmdatei." >&2; exit 1; }
VERSION=$(/usr/libexec/PlistBuddy -c "Print :CFBundleShortVersionString" "$BUILD_APP/Contents/Info.plist")

# Zwischenkopie: build/ wird beim naechsten Bau geloescht, der Helfer braucht sie aber noch.
STAGE="$(mktemp -d "${TMPDIR:-/tmp}/updaterzentrale-neu.XXXXXX")"
ditto "$BUILD_APP" "$STAGE/$APP_NAME.app"
# Der Helfer legt den gebauten Commit erst nach dem Einspielen ab: die App zaehlt neue Commits ab dem
# gebauten Stand, nicht ab HEAD (der nach einem Bau an blockiertem Checkout vorbei zurueckbleibt).
[ "${ABZUG_OK:-0}" = 1 ] && printf '%s' "$QUELL_SHA" > "$STAGE/quelle-commit.txt"
[ -n "$SNAPSHOT" ] && rm -rf "$SNAPSHOT"
SNAPSHOT=""
echo "Gebaut: $VERSION ($STAGE)"

# Ausgabe in eine Datei statt in die Pipe der App: sonst wartet die App auf das Pipe-Ende und
# damit auf ihr eigenes Beenden.
nohup /bin/bash "$PROJECT_DIR/tools/selbstupdate-helfer.sh" "$STAGE/$APP_NAME.app" "$INSTALLED_APP" "$APP_PID" \
    >>"$LOG" 2>&1 </dev/null &
HELFER=$!
if [ -n "$APP_PID" ]; then
    disown
    echo "Die Updater-Zentrale beendet sich gleich selbst und startet danach in der neuen Fassung ($VERSION)."
else
    echo "Die Updater-Zentrale wird geschlossen und in der neuen Fassung gestartet ($VERSION) …"
    if ! wait "$HELFER"; then
        tail -n 4 "$LOG"
        echo "UPDATEZENTRALE_UPDATE_STATUS=failed (neue Fassung nicht eingespielt oder nicht gestartet, siehe $LOG)"
        exit 1
    fi
fi
echo "Fertig — alle Ziele erfolgreich ($VERSION)"
echo "UPDATEZENTRALE_UPDATE_STATUS=started VERSION=$VERSION"
