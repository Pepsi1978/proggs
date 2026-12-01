#!/bin/bash
# Installiert eine Jarvis-APK per adb (Tunnel, WLAN, notfalls Kabel), aber erst nach Rückfrage in Jarvis:
# Ein Overlay über jeder App bietet „Sofort“ oder „In 1 bis 5 Minuten“, damit eine laufende Aufnahme nicht abbricht.
# Ohne Antwort wird nach 30 Sekunden installiert. Die APK liegt schon vor der Frage in einer Installationssitzung am
# Handy, damit „Sofort“ wirklich sofort installiert: Nach der Antwort fehlt nur noch das Abschließen der Sitzung.
# Jarvis verlangt seinen Pflicht-Teil (assets/freigabe-teil.apk in der APK): Nacktes adb install lehnt Android deshalb
# mit INSTALL_FAILED_MISSING_SPLIT ab, nur dieses Skript und UpdateStation installieren ihn mit und stellen die Frage.
# Seit Jarvis 1.8.976 auch für jede andere App (auf-beide.sh ruft es je Gerät auf): Paket und App-Name kommen aus der APK,
# das Jarvis-Fenster nennt den echten Namen und unterscheidet Update und Erstinstallation. Ohne Antwort installiert es
# nach 30 Sekunden, eine gewählte Zeit gilt stattdessen. Pflicht-Teil, Stand-Prüfung gegen origin/main und Aufwecken nur bei Jarvis.
# Aufruf: jarvis-install.sh <apk> [--ziel handy|tablet] [-s <adb-Adresse>]
# --ziel wählt das Gerät über seine feste Seriennummer aus Werkzeuge/adb-wlan/geraete.json (Vorgabe handy = Fold 8,
# tablet = Tab S9 „Jarvis Tablet“). Sind beide verbunden, landet die APK nie auf dem falschen Gerät.
# Kann das Overlay nicht erscheinen, wird nicht installiert.
# Letzte Zeile JARVIS_INSTALL_STATUS: installiert oder fehler.
set -u
# Mac: zusätzlich den adb-Schlüssel des Servers anbieten. Das Tablet zeigt über den Tunnel keine Freigabefrage für neue Rechner,
# kennt aber den Server-Schlüssel (13.11.2026). Wirkt beim Start des adb-Servers; fehlt die Datei, ändert sich nichts.
[ -f "$HOME/SK/Android/adbkey-server" ] && export ADB_VENDOR_KEYS="${ADB_VENDOR_KEYS:-$HOME/SK/Android/adbkey-server}"
JARVIS=de.frank.jarvis
PAKET=$JARVIS
FENSTER=$JARVIS/.ui.InstallFrageDienst
ANTWORT=/sdcard/Android/data/$JARVIS/files/install-antwort.txt
APP_NAME=Jarvis
# Am Handy immer nur ein Lauf: Zwischendatei, Antwortdatei und Overlay gibt es dort je nur einmal, auch über mehrere Rechner hinweg.
SPERRE=/data/local/tmp/jarvis-install.sperre
SPERRE_FRIST_S=900
SPERRE_MEIN=""
ZWISCHENLAGER=/data/local/tmp/jarvis-install.apk
TEIL_IM_APK=assets/freigabe-teil.apk
# Frist des Overlays plus Reserve; sie zählt ab seiner Meldung „offen“, damit jeder Tipp im sichtbaren Fenster noch gilt.
WARTEZEIT_S=33
MELDEFRIST_S=20
WLAN_SKRIPT="$(cd "$(dirname "$0")/.." && pwd)/adb-wlan/adb-wlan.sh"
# Delta-Übertragung: nur geänderte Einträge durch den Tunnel, Rest aus der installierten APK am Handy.
source "$(cd "$(dirname "$0")/.." && pwd)/apk-delta/delta-push.sh"

ende() { echo "JARVIS_INSTALL_STATUS=$1${2:+ ($2)}"; [ "$1" = fehler ] && exit 1; exit 0; }

APK=""; GERAET=""; ZIEL=handy
while [ $# -gt 0 ]; do
  case "$1" in
    -s) GERAET="${2:-}"; shift; [ $# -gt 0 ] && shift ;;
    --ziel) ZIEL="${2:-handy}"; shift; [ $# -gt 0 ] && shift ;;
    *) APK="$1"; shift ;;
  esac
done
[ -f "$APK" ] || ende fehler "APK nicht gefunden: $APK"
ARG_APK="$APK"
# Schnappschuss: Ein paralleler Bau überschreibt app/build/… sonst mitten im Lauf (Basis und Pflicht-Teil aus zwei Bauten:
# INSTALL_FAILED_INVALID_APK „version code … inconsistent“, 21.11.2026).
# mktemp mit XXXXXX: So geht es mit BSD (Mac) und GNU (Server); ohne X lehnt GNU-mktemp die Vorlage ab.
SCHNAPP=$(mktemp "${TMPDIR:-/tmp}/jarvis-install-XXXXXX") || ende fehler "APK ließ sich nicht sichern"
# Bis aufraeumen die Falle übernimmt, räumt diese die Kopie bei jedem frühen Ende weg.
trap 'rm -f "$SCHNAPP"' EXIT
cp "$APK" "$SCHNAPP" && APK="$SCHNAPP" || ende fehler "APK ließ sich nicht sichern"
# Git Bash (Windows, über auf-beide.sh): adb.exe versteht /tmp/… nicht, deshalb in Windows-Form.
command -v cygpath >/dev/null 2>&1 && APK="$(cygpath -m "$APK")"
# Paket und Name der App aus der APK. Ohne lesbares Paket gilt nur eine Jarvis-APK als Jarvis, alles andere bricht ab.
AAPT2="$(ls -d "${ANDROID_HOME:-/nirgends}"/build-tools/*/aapt2* "$HOME/Library/Android/sdk"/build-tools/*/aapt2 "$HOME/Android/Sdk"/build-tools/*/aapt2 "${LOCALAPPDATA:-/nirgends}"/Android/Sdk/build-tools/*/aapt2.exe 2>/dev/null | sort -V | tail -1)"
P=""
if [ -n "$AAPT2" ]; then
  BADGING="$("$AAPT2" dump badging "$APK" 2>/dev/null | tr -d '\r')"
  P="$(echo "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -1)"
  [ -n "$P" ] && { PAKET="$P"; APP_NAME="$P"; }
  N="$(echo "$BADGING" | sed -n "s/^application-label:'\(.*\)'$/\1/p" | head -1 | tr -d "'\"\\\\\$\`")"
  [ -n "$N" ] && APP_NAME="$N"
fi
if [ -z "$P" ]; then
  case "$ARG_APK" in */Jarvis/app/*|*\\Jarvis\\app\\*|[Jj]arvis*.apk|*/[Jj]arvis*.apk) APP_NAME=Jarvis ;; *) ende fehler "Paket der APK nicht lesbar (aapt2 fehlt oder scheitert): $ARG_APK" ;; esac
fi
# Feste Seriennummer des Zielgeräts: Ohne sie (Datei fehlt, altes Repo) gilt wie früher das erste verbundene Gerät.
GERAETE_DATEI="$(cd "$(dirname "$0")/.." && pwd)/adb-wlan/geraete.json"
ZIEL_SERIE=$(awk -v g="\"$ZIEL\":" '$1==g {drin=1; next} drin && /}/ {exit} drin && $1=="\"serial\":" {gsub(/[",\r]/,"",$2); print $2; exit}' "$GERAETE_DATEI" 2>/dev/null)
if [ -z "$ZIEL_SERIE" ] && { [ -f "$GERAETE_DATEI" ] || [ "$ZIEL" != handy ]; }; then ende fehler "Ziel '$ZIEL' steht nicht in $GERAETE_DATEI"; fi

for K in "${ADB:-}" "${ANDROID_HOME:-}/platform-tools/adb" "$HOME/Library/Android/sdk/platform-tools/adb" "$HOME/Android/Sdk/platform-tools/adb" "$(command -v adb 2>/dev/null)"; do
  [ -n "$K" ] && [ -x "$K" ] && { ADB_BIN="$K"; break; }
done
[ -n "${ADB_BIN:-}" ] || ende fehler "adb nicht gefunden"

ist_ziel() {
  [ -z "$ZIEL_SERIE" ] && return 0
  [ "$("$ADB_BIN" -s "$1" shell getprop ro.serialno 2>/dev/null | tr -d '[:space:]')" = "$ZIEL_SERIE" ]
}
# WLAN oder Tunnel (IP:Port) vor Kabel; ohne Verbindung einmal das WLAN-Werkzeug fragen. Nur das Zielgerät zählt.
waehle_geraet() {
  local s kabel=""
  for s in $("$ADB_BIN" devices | awk 'NR>1 && $2=="device" {print $1}'); do
    ist_ziel "$s" </dev/null || continue
    case "$s" in *:[0-9]*) echo "$s"; return ;; esac
    [ -z "$kabel" ] && kabel="$s"
  done
  [ -n "$kabel" ] && echo "$kabel"
}
verbinde() {
  if [ -n "$GERAET" ] && [ "$("$ADB_BIN" -s "$GERAET" get-state 2>/dev/null)" = device ] && ist_ziel "$GERAET"; then return 0; fi
  GERAET=""
  GERAET=$(waehle_geraet)
  [ -n "$GERAET" ] && return 0
  wlan_neu
  GERAET=$(waehle_geraet)
  [ -n "$GERAET" ]
}
# auf-beide.sh setzt JARVIS_INSTALL_OHNE_WLAN_NEU: adb-wlan kann den adb-Server neu starten und bräche dann die parallele
# Installation am anderen Gerät ab. Dort wird nur über die bestehenden Verbindungen erneut gesucht.
wlan_neu() { [ -n "${JARVIS_INSTALL_OHNE_WLAN_NEU:-}" ] || "$WLAN_SKRIPT" --geraet "$ZIEL" >/dev/null 2>&1; }
handy() { "$ADB_BIN" -s "$GERAET" shell "$@" 2>&1 | tr -d '\r'; }

SITZUNG=""
ABGESCHLOSSEN=""
SERIE=""
TEIL_DATEI=""
# Auch bei Abbruch: Die Sitzung hält sonst die ganze APK am Handy, bis Android sie Tage später entsorgt.
aufraeumen() {
  rm -f "${SCHNAPP:-}"
  # Nach einem Verbindungsabriss erst neu verbinden; auf einem anderen Gerät gehört uns dort nichts.
  [ -n "$SERIE" ] || { [ -n "$TEIL_DATEI" ] && rm -f "$TEIL_DATEI"; return 0; }
  # verbinde prüft die bisherige Adresse selbst und wechselt nur, wenn sie nicht mehr antwortet (sonst bliebe die Sperre liegen).
  if [ -n "${SPERRE_MEIN:-}" ] && verbinde && [ "$(handy getprop ro.serialno)" = "$SERIE" ]; then
    [ -n "$SITZUNG" ] && [ -z "$ABGESCHLOSSEN" ] && handy pm install-abandon "$SITZUNG" >/dev/null
    handy rm -f "$ZWISCHENLAGER" "$ANTWORT" >/dev/null
    handy rm -rf "$SPERRE" >/dev/null
  fi
  [ -n "$TEIL_DATEI" ] && rm -f "$TEIL_DATEI"
}
trap aufraeumen EXIT
trap 'exit 130' INT TERM

nimm_sperre() {
  local bis alter jetzt
  bis=$(( $(date +%s) + SPERRE_FRIST_S + 60 ))
  while [ -n "$(handy mkdir "$SPERRE")" ]; do
    # Ein abgestürzter Lauf hinterlässt die Sperre: Älter als jeder echte Lauf heißt verwaist.
    alter=$(handy stat -c %Y "$SPERRE")
    jetzt=$(handy date +%s)
    # Gerade freigegeben oder Lesefehler: Dann ist hier nichts verwaist.
    case "$alter$jetzt" in ''|*[!0-9]*) alter=$jetzt ;; esac
    case "$jetzt" in ''|*[!0-9]*) alter=0; jetzt=0 ;; esac
    [ $(( jetzt - alter )) -gt "$SPERRE_FRIST_S" ] && { handy rm -rf "$SPERRE" >/dev/null; continue; }
    # Abgebrochener Lauf auf diesem Rechner (Prozess tot): sofort frei statt 15 Minuten warten.
    set -- $(handy cat "$SPERRE/eigner")
    [ "$#" -eq 2 ] && [ "$1" = "$(hostname)" ] && ! kill -0 "$2" 2>/dev/null && { handy rm -rf "$SPERRE" >/dev/null; continue; }
    [ "$(date +%s)" -ge "$bis" ] && ende fehler "Eine andere Jarvis-Installation blockiert das Handy"
    [ -z "${SPERRE_GEMELDET:-}" ] && { echo "Eine andere Jarvis-Installation läuft, warte ..."; SPERRE_GEMELDET=1; }
    sleep 3
    verbinde || ende fehler "Gerät ($ZIEL) nicht erreichbar"
  done
  SPERRE_MEIN=1
  handy "echo '$(hostname) $$' > $SPERRE/eigner" >/dev/null
  handy rm -f '/data/local/tmp/jarvis-install*.apk' >/dev/null
}
bereite_vor() {
  # Vor dem minutenlangen Hochladen: Ist am Gerät schon eine neuere Fassung (parallele Sitzung), lehnte Android am Ende mit
# INSTALL_FAILED_VERSION_DOWNGRADE ab. Dann sofort mit klarem Hinweis abbrechen.
if [ -n "$AAPT2" ]; then
  APK_CODE="$("$AAPT2" dump badging "$APK" 2>/dev/null | head -1 | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")"
  AM_GERAET="$(handy dumpsys package "$PAKET" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1)"
  if [ -n "$APK_CODE" ] && [ -n "$AM_GERAET" ] && [ "$AM_GERAET" -gt "$APK_CODE" ]; then
    ende fehler "Am Gerät ist schon versionCode $AM_GERAET, die APK hat erst $APK_CODE (vermutlich hat eine parallele Sitzung installiert): Stand holen, Version anheben, neu bauen"
  fi
  # Liegt auf origin/main schon eine neuere Fassung (parallele Sitzung baut und installiert sie), wäre das Hochladen vergeudet.
  REPO="$(cd "$(dirname "$0")/../.." && pwd)"
  [ "$PAKET" = "$JARVIS" ] || MAIN_CODE=""
  [ "$PAKET" = "$JARVIS" ] && \
  git -C "$REPO" fetch -q origin main 2>/dev/null
  [ "$PAKET" = "$JARVIS" ] && MAIN_CODE="$(git -C "$REPO" show origin/main:Jarvis/app/src/main/assets/versionslog.json 2>/dev/null | grep -o '"versionCode": *[0-9]*' | tail -1 | grep -o '[0-9]*$')"
  if [ -n "$APK_CODE" ] && [ -n "$MAIN_CODE" ] && [ "$MAIN_CODE" -gt "$APK_CODE" ]; then
    ende fehler "Auf origin/main liegt schon Jarvis versionCode $MAIN_CODE, die APK hat erst $APK_CODE (parallele Sitzung): nicht hochladen; Stand holen und neu bauen oder die andere Sitzung installieren lassen"
  fi
fi

echo "Lade die APK vorab aufs Handy über $GERAET ..."
  if ! delta_push "$ADB_BIN" "$GERAET" "$APK" "$ZWISCHENLAGER" "$PAKET"; then
    # Hängender Tunnel: Das WLAN-Werkzeug verbindet neu, oft direkt im LAN; dann ein zweiter Versuch am selben Gerät.
    # Wie jarvis-install.ps1 (M4).
    local alte="$GERAET"
    wlan_neu
    GERAET=$(waehle_geraet)
    if [ -n "$GERAET" ] && [ "$(handy getprop ro.serialno)" = "$SERIE" ]; then
      echo "Neuer Versuch über $GERAET ..."
      _delta_voll "$ADB_BIN" "$GERAET" "$APK" "$ZWISCHENLAGER" || ende fehler "APK ließ sich nicht aufs Handy laden"
    else
      GERAET="$alte"
      ende fehler "APK ließ sich nicht aufs Handy laden"
    fi
  fi
  local groesse ausgabe teil_groesse=0
  groesse=$(wc -c < "$APK" | tr -d ' ')
  # Ältere Jarvis-APKs haben den Teil noch nicht und brauchen ihn auch nicht.
  if [ "$PAKET" = "$JARVIS" ] && unzip -l "$APK" "$TEIL_IM_APK" >/dev/null 2>&1; then
    TEIL_DATEI=$(mktemp) || ende fehler "Keine Temp-Datei für den Pflicht-Teil"
    unzip -p "$APK" "$TEIL_IM_APK" > "$TEIL_DATEI" || ende fehler "Pflicht-Teil ließ sich nicht aus der APK holen"
    teil_groesse=$(wc -c < "$TEIL_DATEI" | tr -d ' ')
  fi
  ausgabe=$(handy pm install-create -r -S "$(( groesse + teil_groesse ))")
  SITZUNG=$(echo "$ausgabe" | sed -n 's/.*\[\([0-9]*\)\].*/\1/p')
  [ -n "$SITZUNG" ] || ende fehler "Installationssitzung ließ sich nicht anlegen: $ausgabe"
  ausgabe=$(handy pm install-write -S "$groesse" "$SITZUNG" base.apk "$ZWISCHENLAGER")
  handy rm -f "$ZWISCHENLAGER" >/dev/null
  echo "$ausgabe" | grep -q '^Success' || ende fehler "APK ließ sich nicht in die Sitzung schreiben: $ausgabe"
  if [ -n "$TEIL_DATEI" ]; then
    _delta_voll "$ADB_BIN" "$GERAET" "$TEIL_DATEI" "$ZWISCHENLAGER" || ende fehler "Pflicht-Teil ließ sich nicht aufs Handy laden"
    ausgabe=$(handy pm install-write -S "$teil_groesse" "$SITZUNG" freigabe.apk "$ZWISCHENLAGER")
    handy rm -f "$ZWISCHENLAGER" >/dev/null
    echo "$ausgabe" | grep -q '^Success' || ende fehler "Pflicht-Teil ließ sich nicht in die Sitzung schreiben: $ausgabe"
  fi
}
installiere() {
  verbinde || ende fehler "Gerät ($ZIEL) nicht erreichbar"
  # Nach einem Verbindungsabriss kann die Adresse wechseln (WLAN, Tunnel); die Sitzung gilt aber nur auf diesem Handy.
  [ "$(handy getprop ro.serialno)" = "$SERIE" ] || ende fehler "anderes Gerät verbunden, Sitzung gehört zu $SERIE"
  local ausgabe
  ausgabe=$(handy pm install-commit "$SITZUNG")
  echo "$ausgabe" | tail -1
  if echo "$ausgabe" | grep -q '^Success'; then
    ABGESCHLOSSEN=1
    delta_merken "$APK" "$PAKET"
    # Samsung startet Jarvis nach dem Update nicht immer von selbst (war die App vorn, fehlten Dienst und Verbindung bis zum
    # nächsten Öffnen): den Prozess wecken. Ältere Fassungen kennen die Aktion nicht, dann passiert nichts.
    [ "$PAKET" = "$JARVIS" ] && handy am broadcast -a de.frank.jarvis.AUFWACHEN -p "$PAKET" >/dev/null
    ende installiert "$GERAET"
  fi
  ende fehler "Installation gescheitert: $(echo "$ausgabe" | tail -1)"
}

# Eine ausdrücklich genannte Adresse muss zum Ziel passen: Sonst landete die APK stillschweigend auf dem anderen Gerät.
if [ -n "$GERAET" ] && [ -n "$ZIEL_SERIE" ] && [ "$("$ADB_BIN" -s "$GERAET" get-state 2>/dev/null)" = device ] && ! ist_ziel "$GERAET"; then
  ende fehler "Die Adresse $GERAET gehört laut geraete.json nicht zum Ziel '$ZIEL'. Das gemeinte Gerät mit --ziel handy oder --ziel tablet nennen."
fi
verbinde || ende fehler "Gerät ($ZIEL) nicht erreichbar"
SERIE=$(handy getprop ro.serialno)
# Erstinstallation oder Update: Nur so nennt das Fenster den richtigen Satz.
ERST=false
handy pm path "$PAKET" | grep -q '^package:' || ERST=true
echo "App: $APP_NAME ($PAKET), $([ $ERST = true ] && echo Erstinstallation || echo Update)"
nimm_sperre
bereite_vor

KENNUNG="$(date +%s)-$$"
handy rm -f "$ANTWORT" >/dev/null
# Für andere Apps braucht es Jarvis ab 1.8.977 (versionCode 988): Ältere Fassungen nennten sonst „Jarvis“ statt der App.
if [ "$PAKET" != "$JARVIS" ]; then
  JV="$(handy dumpsys package "$JARVIS" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1)"
  if [ -z "$JV" ] || [ "$JV" -lt 988 ]; then
    echo "Jarvis am Gerät ist zu alt oder fehlt (${JV:-keins}), installiere $APP_NAME ohne Rückfrage."
    installiere
  fi
fi

START=$(handy am start-foreground-service -n "$FENSTER" --es kennung "$KENNUNG" --es app "'$APP_NAME'" --ez erst "$ERST")
if echo "$START" | grep -q "Not found"; then
  # Jarvis fehlt am Gerät oder kennt das Overlay noch nicht: nur dann ohne Rückfrage.
  echo "Jarvis am Gerät hat das Installationsfenster nicht, installiere ohne Rückfrage."
  installiere
fi
echo "$START" | grep -q "^Error" && ende fehler "Overlay ließ sich nicht öffnen: $(echo "$START" | grep -m1 '^Error')"

MELDUNG_BIS=$(( $(date +%s) + MELDEFRIST_S ))
BIS=""
WAHL=""
while :; do
  JETZT=$(date +%s)
  [ -n "$BIS" ] && [ "$JETZT" -ge "$BIS" ] && break
  if [ -z "$BIS" ] && [ "$JETZT" -ge "$MELDUNG_BIS" ]; then
    # Andere Apps dürfen nicht an einem hängenden Jarvis scheitern (abgeglichene Apps brauchen gleiche Fassungen).
    [ "$PAKET" != "$JARVIS" ] && { echo "Jarvis-Fenster hat sich nicht gemeldet, installiere $APP_NAME ohne Rückfrage."; installiere; }
    ende fehler "Overlay hat sich nicht gemeldet, nicht installiert"
  fi
  ZEILE=$(handy cat "$ANTWORT")
  case "$ZEILE" in
    "$KENNUNG offen")
      if [ -z "$BIS" ]; then
        BIS=$(( JETZT + WARTEZEIT_S ))
        echo "Overlay geöffnet, warte auf Antwort ..."
      fi ;;
    "$KENNUNG fehler")
      [ "$PAKET" != "$JARVIS" ] && { echo "Jarvis-Fenster konnte nicht erscheinen, installiere $APP_NAME ohne Rückfrage."; installiere; }
      ende fehler "Overlay konnte nicht erscheinen, nicht installiert" ;;
    "$KENNUNG "*) WAHL="${ZEILE#* }"; break ;;
  esac
  sleep 0.2
done

# Keine Antwort gelesen: Ein Verbindungsabriss während der Frist darf eine gewählte Zeit nie überspringen. Deshalb vor dem
# automatischen Start neu verbinden und die Antwortdatei noch einmal lesen (das Fenster schreibt sie, auch wenn wir gerade
# nichts lesen konnten). Erst wenn sie wirklich nichts enthält, gilt „keine Antwort“.
if [ -z "$WAHL" ]; then
  NACH_BIS=$(( $(date +%s) + 30 ))
  while :; do
    if verbinde && [ "$(handy getprop ro.serialno)" = "$SERIE" ]; then
      ZEILE=$(handy cat "$ANTWORT")
      case "$ZEILE" in "$KENNUNG "[0-5]) WAHL="${ZEILE#* }" ;; esac
      break
    fi
    [ "$(date +%s)" -ge "$NACH_BIS" ] && ende fehler "Gerät nach der Frage nicht mehr erreichbar, nicht installiert"
    sleep 2
  done
fi

case "$WAHL" in
  "") echo "Keine Antwort: installiere jetzt." ;;
  0) echo "Gewählt: Sofort" ;;
  [1-5]) echo "Gewählt: in $WAHL Minute(n), Installation um $(date -v+"${WAHL}"M +%H:%M 2>/dev/null || date -d "+$WAHL minutes" +%H:%M) Uhr"; sleep $(( WAHL * 60 )) ;;
  *) ende fehler "unbekannte Antwort: $WAHL" ;;
esac
installiere
