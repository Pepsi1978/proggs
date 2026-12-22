#!/bin/bash
# Installiert eine oder mehrere APKs per adb (Tunnel, WLAN, notfalls Kabel), aber erst nach Rückfrage in Jarvis:
# Ein Overlay über jeder App bietet „Sofort“ oder „In 1 bis 5 Minuten“, damit eine laufende Aufnahme nicht abbricht.
# Die APKs liegen schon vor der Frage in Installationssitzungen am Gerät, damit „Sofort“ wirklich sofort installiert:
# Nach der Antwort fehlt nur noch das Abschließen der Sitzungen.
# Jarvis verlangt seinen Pflicht-Teil (assets/freigabe-teil.apk in der APK): Nacktes adb install lehnt Android deshalb
# mit INSTALL_FAILED_MISSING_SPLIT ab, nur dieses Skript und UpdateStation installieren ihn mit und stellen die Frage.
# Seit Jarvis 1.8.976 auch für jede andere App (auf-beide.sh ruft es je Gerät auf): Paket und App-Name kommen aus der APK,
# das Fenster nennt den echten Namen und unterscheidet Update und Erstinstallation. Pflicht-Teil, Stand-Prüfung gegen
# origin/main und Aufwecken nur bei Jarvis.
# Mehrere APKs (ab Jarvis 1.8.979, versionCode 990): eine gemeinsame Frage mit allen App-Namen, eine Antwort für genau
# diesen Lauf; danach wird jede Sitzung einzeln abgeschlossen (Jarvis zuletzt), ein Fehler bei einer App hält die anderen
# nicht auf. Ältere Jarvis-Fassungen fragen je APK nacheinander mit der Einzelfrage.
# Was ohne Antwort passiert:
#   - Fenster erscheint, niemand tippt: Es schließt nach 30 Sekunden, das Skript liest die Antwortdatei noch einmal
#     (nach einem Verbindungsabriss erst neu verbinden, bis zu 30 Sekunden) und installiert dann sofort.
#   - Gerät danach nicht mehr erreichbar: nichts installiert, Status fehler.
#   - Fenster kann nicht erscheinen oder meldet sich nicht binnen 20 Sekunden (Jarvis fehlt am Gerät, ist älter als 1.8.977,
#     Overlay-Recht fehlt): andere Apps ohne Frage installieren, Jarvis selbst nicht; fehlt Jarvis ganz, auch Jarvis ohne Frage.
# Aufruf: jarvis-install.sh <apk> [<apk> …] [--ziel handy|tablet] [-s <adb-Adresse>]
# --ziel wählt das Gerät über seine feste Seriennummer aus Werkzeuge/adb-wlan/geraete.json (Vorgabe handy = Fold 8,
# tablet = Tab S9 „Jarvis Tablet“). Sind beide verbunden, landet die APK nie auf dem falschen Gerät.
# Letzte Zeile JARVIS_INSTALL_STATUS: installiert oder fehler. Bei mehreren APKs zusätzlich je APK eine Zeile
# „JARVIS_INSTALL_ERGEBNIS <Nr> installiert|fehler (<Grund>)“ (Nr = Stelle in der Aufrufliste ab 1); der Gesamtstatus
# ist nur dann installiert, wenn alle gelungen sind.
# Bash 3.2 (Mac): keine leeren Arrays mit "${a[@]}" unter set -u, keine assoziativen Arrays.
set -u
# Git Bash (Windows): Pfade am Gerät (/data/local/tmp/…, /sdcard/…) nie in Windows-Pfade umschreiben lassen; lokale Dateien
# gehen dafür ausdrücklich per cygpath -m an adb.exe.
export MSYS_NO_PATHCONV=1
# Mac: zusätzlich den adb-Schlüssel des Servers anbieten. Das Tablet zeigt über den Tunnel keine Freigabefrage für neue Rechner,
# kennt aber den Server-Schlüssel (13.11.2026). Wirkt beim Start des adb-Servers; fehlt die Datei, ändert sich nichts.
[ -f "$HOME/SK/Android/adbkey-server" ] && export ADB_VENDOR_KEYS="${ADB_VENDOR_KEYS:-$HOME/SK/Android/adbkey-server}"
JARVIS=de.frank.jarvis
FENSTER=$JARVIS/.ui.InstallFrageDienst
ANTWORT=/sdcard/Android/data/$JARVIS/files/install-antwort.txt
# Fenster mit App-Namen ab Jarvis 1.8.977, Sammelfrage ab 1.8.979.
FENSTER_NAME_AB=988
SAMMEL_AB=990
# Am Handy immer nur ein Lauf: Zwischendatei, Antwortdatei und Overlay gibt es dort je nur einmal, auch über mehrere Rechner hinweg.
SPERRE=/data/local/tmp/jarvis-install.sperre
SPERRE_FRIST_S=900
SPERRE_MEIN=""
ZWISCHENLAGER=/data/local/tmp/jarvis-install.apk
TEIL_IM_APK=assets/freigabe-teil.apk
# Frist des Overlays plus Reserve; sie zählt ab seiner Meldung „offen“, damit jeder Tipp im sichtbaren Fenster noch gilt.
WARTEZEIT_S=33
MELDEFRIST_S=20
WERKZEUGE="$(cd "$(dirname "$0")/.." && pwd)"
WLAN_SKRIPT="$WERKZEUGE/adb-wlan/adb-wlan.sh"
# Delta-Übertragung: nur geänderte Einträge durch den Tunnel, Rest aus der installierten APK am Handy.
source "$WERKZEUGE/apk-delta/delta-push.sh"

# Pflicht-Teil aus der APK ($1) nach $2 holen. Rückgabe 3 = APK enthält ihn nicht. Git Bash hat kein unzip: dann Python.
teil_holen() {
  if command -v unzip >/dev/null 2>&1; then
    unzip -l "$1" "$TEIL_IM_APK" >/dev/null 2>&1 || return 3
    unzip -p "$1" "$TEIL_IM_APK" > "$2"
    return
  fi
  local py; for py in python3 python; do
    "$py" -c 'import zipfile' >/dev/null 2>&1 || continue
    "$py" -c 'import sys,zipfile
z=zipfile.ZipFile(sys.argv[1])
if sys.argv[2] not in z.namelist(): sys.exit(3)
open(sys.argv[3],"wb").write(z.read(sys.argv[2]))' "$1" "$TEIL_IM_APK" "$2"
    return
  done
  return 1
}

ende() { echo "JARVIS_INSTALL_STATUS=$1${2:+ ($2)}"; [ "$1" = fehler ] && exit 1; exit 0; }

ARG_I=(); GERAET=""; ZIEL=handy
while [ $# -gt 0 ]; do
  case "$1" in
    -s) GERAET="${2:-}"; shift; [ $# -gt 0 ] && shift ;;
    --ziel) ZIEL="${2:-handy}"; shift; [ $# -gt 0 ] && shift ;;
    *) ARG_I[${#ARG_I[@]}]="$1"; shift ;;
  esac
done
N=${#ARG_I[@]}
[ "$N" -gt 0 ] || ende fehler "APK nicht gefunden: "
for A in "${ARG_I[@]}"; do [ -f "$A" ] || ende fehler "APK nicht gefunden: $A"; done
SAMMEL=""; [ "$N" -gt 1 ] && SAMMEL=1

# Je APK: Schnappschuss, Paket, Name, versionCode, Erstinstallation, Sitzung, Pflicht-Teil, Stand und Grund.
APK_I=(); PAKET_I=(); NAME_I=(); CODE_I=(); VNAME_I=(); ERST_I=(); SITZ_I=(); TEIL_I=(); STAND_I=(); GRUND_I=()
# Bis aufraeumen die Falle übernimmt, räumt diese die Kopien bei jedem frühen Ende weg.
weg_mit_kopien() { local i=0; while [ $i -lt ${#APK_I[@]} ]; do rm -f "${APK_I[$i]}"; i=$((i + 1)); done; }
trap weg_mit_kopien EXIT
AAPT2="$(ls -d "${ANDROID_HOME:-/nirgends}"/build-tools/*/aapt2* "$HOME/android-sdk"/build-tools/*/aapt2 "$HOME/Library/Android/sdk"/build-tools/*/aapt2 "$HOME/Android/Sdk"/build-tools/*/aapt2 "${LOCALAPPDATA:-/nirgends}"/Android/Sdk/build-tools/*/aapt2.exe 2>/dev/null | sort -V | tail -1)"
I=0
while [ $I -lt "$N" ]; do
  ARG="${ARG_I[$I]}"
  # Schnappschuss: Ein paralleler Bau überschreibt app/build/… sonst mitten im Lauf (Basis und Pflicht-Teil aus zwei Bauten:
  # INSTALL_FAILED_INVALID_APK „version code … inconsistent“, 21.11.2026).
  # mktemp mit XXXXXX: So geht es mit BSD (Mac) und GNU (Server); ohne X lehnt GNU-mktemp die Vorlage ab.
  K=$(mktemp "${TMPDIR:-/tmp}/jarvis-install-XXXXXX") || ende fehler "APK ließ sich nicht sichern"
  APK_I[$I]="$K"
  cp "$ARG" "$K" || ende fehler "APK ließ sich nicht sichern"
  # Git Bash (Windows, über auf-beide.sh): adb.exe versteht /tmp/… nicht, deshalb in Windows-Form.
  command -v cygpath >/dev/null 2>&1 && K="$(cygpath -m "$K")"
  # Paket und Name der App aus der APK. Ohne lesbares Paket gilt nur eine Jarvis-APK als Jarvis, alles andere scheitert.
  P=""; NAME=""; CODE=""; VNAME=""
  if [ -n "$AAPT2" ]; then
    BADGING="$("$AAPT2" dump badging "$K" 2>/dev/null | tr -d '\r')"
    P="$(echo "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -1)"
    CODE="$(echo "$BADGING" | head -1 | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p")"
    VNAME="$(echo "$BADGING" | head -1 | sed -n "s/.*versionName='\([^']*\)'.*/\1/p")"
    # „|“ trennt die Namen der Sammelfrage, Anführungszeichen und Shell-Zeichen würden den Aufruf am Gerät brechen.
    NAME="$(echo "$BADGING" | sed -n "s/^application-label:'\(.*\)'$/\1/p" | head -1 | tr -d "'\"\\\\\$\`|")"
  fi
  STAND="bereit"; GRUND=""
  if [ -z "$P" ]; then
    case "$ARG" in
      */Jarvis/app/*|*\\Jarvis\\app\\*|[Jj]arvis*.apk|*/[Jj]arvis*.apk) P=$JARVIS; NAME=Jarvis ;;
      *) [ -z "$SAMMEL" ] && ende fehler "Paket der APK nicht lesbar (aapt2 fehlt oder scheitert): $ARG"
         STAND=fehler; GRUND="Paket der APK nicht lesbar (aapt2 fehlt oder scheitert)"; P="?"; NAME="${ARG##*[/\\]}" ;;
    esac
  fi
  [ -n "$NAME" ] || NAME="$P"
  APK_I[$I]="$K"; PAKET_I[$I]="$P"; NAME_I[$I]="$NAME"; CODE_I[$I]="$CODE"; VNAME_I[$I]="$VNAME"; ERST_I[$I]=false
  SITZ_I[$I]=""; TEIL_I[$I]=""; STAND_I[$I]="$STAND"; GRUND_I[$I]="$GRUND"
  I=$((I + 1))
done

# Feste Seriennummer des Zielgeräts: Ohne sie (Datei fehlt, altes Repo) gilt wie früher das erste verbundene Gerät.
GERAETE_DATEI="$WERKZEUGE/adb-wlan/geraete.json"
ZIEL_SERIE=$(awk -v g="\"$ZIEL\":" '$1==g {drin=1; next} drin && /}/ {exit} drin && $1=="\"serial\":" {gsub(/[",\r]/,"",$2); print $2; exit}' "$GERAETE_DATEI" 2>/dev/null)
if [ -z "$ZIEL_SERIE" ] && { [ -f "$GERAETE_DATEI" ] || [ "$ZIEL" != handy ]; }; then ende fehler "Ziel '$ZIEL' steht nicht in $GERAETE_DATEI"; fi

for K in "${ADB:-}" "${ANDROID_HOME:-}/platform-tools/adb" "$HOME/android-sdk/platform-tools/adb" "$HOME/Library/Android/sdk/platform-tools/adb" "$HOME/Android/Sdk/platform-tools/adb" "$(command -v adb 2>/dev/null)"; do
  [ -n "$K" ] && [ -x "$K" ] && { ADB_BIN="$K"; break; }
done
[ -n "${ADB_BIN:-}" ] || ende fehler "adb nicht gefunden"

ist_ziel() {
  [ -z "$ZIEL_SERIE" ] && return 0
  [ "$("$ADB_BIN" -s "$1" shell getprop ro.serialno 2>/dev/null | tr -d '[:space:]')" = "$ZIEL_SERIE" ]
}
# WLAN oder Tunnel (IP:Port) vor Kabel; ohne Verbindung einmal das WLAN-Werkzeug fragen. Nur das Zielgerät zählt.
# WLAN im selben Netz vor Tunnel (10.8.0.x): Große APKs laufen dort um ein Vielfaches schneller (16.12.2026: 528 MB in 2 statt über 20 Minuten).
waehle_geraet() {
  local s kabel="" tunnel=""
  for s in $("$ADB_BIN" devices | awk 'NR>1 && $2=="device" {print $1}'); do
    ist_ziel "$s" </dev/null || continue
    case "$s" in
      10.8.0.*:[0-9]*) [ -z "$tunnel" ] && tunnel="$s" ;;
      *:[0-9]*) echo "$s"; return ;;
      *) [ -z "$kabel" ] && kabel="$s" ;;
    esac
  done
  [ -n "$tunnel" ] && { echo "$tunnel"; return; }
  [ -n "$kabel" ] && echo "$kabel"
}
# Letzte funktionierende Netzadresse: Nach einem kurzen Abriss genügt oft ein adb connect, ohne den adb-Server neu zu starten.
LETZTE=""
verbinde() {
  if [ -n "$GERAET" ] && [ "$("$ADB_BIN" -s "$GERAET" get-state 2>/dev/null)" = device ] && ist_ziel "$GERAET"; then return 0; fi
  [ -n "$GERAET" ] && LETZTE="$GERAET"
  GERAET=""
  GERAET=$(waehle_geraet)
  [ -n "$GERAET" ] && return 0
  wlan_neu
  GERAET=$(waehle_geraet)
  [ -n "$GERAET" ]
}
# auf-beide.sh setzt JARVIS_INSTALL_OHNE_WLAN_NEU: adb-wlan kann den adb-Server neu starten und bräche dann die parallele
# Installation am anderen Gerät ab. Dort wird nur die zuletzt genutzte Adresse neu verbunden (adb connect, kein Neustart).
# Läuft auf diesem Rechner gleichzeitig ein zweites jarvis-install (Handy und Tablet parallel gestartet), gilt dasselbe:
# Ein adb-Neustart würde dessen Übertragung abbrechen (Sitzung 05.12.2026: ganze APK ein zweites Mal übertragen).
andere_installation() {
  local pid
  for pid in $(pgrep -f "jarvis-install/jarvis-install.sh" 2>/dev/null); do
    [ "$pid" = "$$" ] && continue
    [ "$(ps -o ppid= -p "$pid" 2>/dev/null | tr -d ' ')" = "$$" ] && continue
    return 0
  done
  return 1
}
wlan_neu() {
  if [ -n "${JARVIS_INSTALL_OHNE_WLAN_NEU:-}" ] || andere_installation; then
    case "$LETZTE" in *:[0-9]*) "$ADB_BIN" connect "$LETZTE" >/dev/null 2>&1 ;; esac
  else
    "$WLAN_SKRIPT" --geraet "$ZIEL" >/dev/null 2>&1
  fi
}
handy() { "$ADB_BIN" -s "$GERAET" shell "$@" 2>&1 | tr -d '\r'; }
# Nach einer Wartezeit (Frist, gewählte Minuten) kann der Tunnel kurz weg sein: bis zu 30 Sekunden neu verbinden,
# aber nur zurück zum selben Gerät, denn die Sitzungen gelten nur dort.
verbinde_geduldig() {
  local bis=$(( $(date +%s) + 30 ))
  while :; do
    if verbinde && [ "$(handy getprop ro.serialno)" = "$SERIE" ]; then return 0; fi
    [ "$(date +%s)" -ge "$bis" ] && return 1
    sleep 2
  done
}

SERIE=""
FRAGE_OFFEN=""
# Auch bei Abbruch: Jede Sitzung hält sonst die ganze APK am Handy, bis Android sie Tage später entsorgt.
aufraeumen() {
  local i
  [ -n "${SPERRE_WAECHTER:-}" ] && kill "$SPERRE_WAECHTER" 2>/dev/null
  weg_mit_kopien
  # Nach einem Verbindungsabriss erst neu verbinden; auf einem anderen Gerät gehört uns dort nichts.
  if [ -n "$SERIE" ] && [ -n "${SPERRE_MEIN:-}" ] && verbinde && [ "$(handy getprop ro.serialno)" = "$SERIE" ]; then
    i=0
    while [ $i -lt "$N" ]; do
      [ -n "${SITZ_I[$i]}" ] && [ "${STAND_I[$i]}" != installiert ] && handy pm install-abandon "${SITZ_I[$i]}" >/dev/null
      i=$((i + 1))
    done
    # Abbruch während der Frage: Das Fenster soll nicht weiter fragen, wenn niemand mehr wartet.
    [ -n "$FRAGE_OFFEN" ] && handy am stop-service -n "$FENSTER" >/dev/null
    handy rm -f "$ZWISCHENLAGER" "$ANTWORT" >/dev/null
    handy rm -rf "$SPERRE" >/dev/null
  fi
  i=0
  while [ $i -lt "$N" ]; do [ -n "${TEIL_I[$i]:-}" ] && rm -f "${TEIL_I[$i]}"; i=$((i + 1)); done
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
    verbinde || ende fehler "Gerät ($ZIEL) nicht erreichbar, adb-wlan schon versucht"
  done
  SPERRE_MEIN=1
  handy "echo '$(hostname) $$' > $SPERRE/eigner" >/dev/null
  # Ein einzelner Upload kann länger als die Sperrfrist dauern: Dann hielt eine zweite Sitzung die Sperre für verwaist und
  # löschte das Zwischenlager mitten im Upload (16.12.2026). Deshalb minütlich im Hintergrund frisch halten.
  ( while sleep 60; do handy touch "$SPERRE" >/dev/null 2>&1; done ) </dev/null >/dev/null 2>&1 &
  SPERRE_WAECHTER=$!
  handy rm -f '/data/local/tmp/jarvis-install*.apk' >/dev/null
}
# Lange Läufe (mehrere Uploads durch den Tunnel, dann bis zu 5 Minuten Wartezeit) dürfen nie als verwaist gelten:
# Sonst nähme eine zweite Sitzung nach 15 Minuten die Sperre und überschriebe Antwortdatei und Fenster.
frische_sperre() { [ -n "$SPERRE_MEIN" ] && handy touch "$SPERRE" >/dev/null; return 0; }

# Bereitet die Sitzung der APK Nr. $1 vor. Rückgabe 1 mit Grund in GRUND (bei einer einzelnen APK beendet der Aufrufer).
bereite_vor() {
  local i=$1 apk="${APK_I[$1]}" paket="${PAKET_I[$1]}" am_geraet main_code repo alte groesse ausgabe teil_groesse=0 sitzung teil=""
  GRUND=""
  # Vor dem minutenlangen Hochladen: Ist am Gerät schon eine neuere Fassung (parallele Sitzung), lehnte Android am Ende mit
  # INSTALL_FAILED_VERSION_DOWNGRADE ab. Dann sofort mit klarem Hinweis abbrechen.
  if [ -n "${CODE_I[$i]}" ]; then
    am_geraet="$(handy dumpsys package "$paket" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1)"
    if [ -n "$am_geraet" ] && [ "$am_geraet" -gt "${CODE_I[$i]}" ]; then
      GRUND="Am Gerät ist schon versionCode $am_geraet, die APK hat erst ${CODE_I[$i]} (vermutlich hat eine parallele Sitzung installiert): Stand holen, Version anheben, neu bauen"
      return 1
    fi
    # Liegt auf origin/main schon eine neuere Jarvis-Fassung (parallele Sitzung baut und installiert sie), wäre das Hochladen vergeudet.
    if [ "$paket" = "$JARVIS" ]; then
      repo="$(cd "$WERKZEUGE/.." && pwd)"
      git -C "$repo" fetch -q origin main 2>/dev/null
      main_code="$(git -C "$repo" show origin/main:Jarvis/app/src/main/assets/versionslog.json 2>/dev/null | grep -o '"versionCode": *[0-9]*' | tail -1 | grep -o '[0-9]*$')"
      if [ -n "$main_code" ] && [ "$main_code" -gt "${CODE_I[$i]}" ]; then
        GRUND="Auf origin/main liegt schon Jarvis versionCode $main_code, die APK hat erst ${CODE_I[$i]} (parallele Sitzung): nicht hochladen; Stand holen und neu bauen oder die andere Sitzung installieren lassen"
        return 1
      fi
    fi
  fi

  echo "Lade ${NAME_I[$i]} vorab aufs Gerät über $GERAET ..."
  if ! delta_push "$ADB_BIN" "$GERAET" "$apk" "$ZWISCHENLAGER" "$paket"; then
    # Hängender Tunnel: Das WLAN-Werkzeug verbindet neu, oft direkt im LAN; dann ein zweiter Versuch am selben Gerät.
    # Wie jarvis-install.ps1 (M4).
    alte="$GERAET"
    LETZTE="$GERAET"
    wlan_neu
    GERAET=$(waehle_geraet)
    if [ -n "$GERAET" ] && [ "$(handy getprop ro.serialno)" = "$SERIE" ]; then
      echo "Neuer Versuch über $GERAET ..."
      _delta_voll "$ADB_BIN" "$GERAET" "$apk" "$ZWISCHENLAGER" || { GRUND="APK ließ sich nicht aufs Handy laden"; return 1; }
    else
      GERAET="$alte"
      GRUND="APK ließ sich nicht aufs Handy laden"
      return 1
    fi
  fi
  groesse=$(wc -c < "$apk" | tr -d ' ')
  # Ältere Jarvis-APKs haben den Teil noch nicht und brauchen ihn auch nicht.
  if [ "$paket" = "$JARVIS" ]; then
    teil=$(mktemp) || { GRUND="Keine Temp-Datei für den Pflicht-Teil"; return 1; }
    command -v cygpath >/dev/null 2>&1 && teil="$(cygpath -m "$teil")"
    TEIL_I[$i]="$teil"
    teil_holen "$apk" "$teil"
    case $? in
      0) teil_groesse=$(wc -c < "$teil" | tr -d ' ') ;;
      3) rm -f "$teil"; teil=""; TEIL_I[$i]="" ;;
      *) GRUND="Pflicht-Teil ließ sich nicht aus der APK holen"; return 1 ;;
    esac
  fi
  ausgabe=$(handy pm install-create -r -S "$(( groesse + teil_groesse ))")
  sitzung=$(echo "$ausgabe" | sed -n 's/.*\[\([0-9]*\)\].*/\1/p')
  [ -n "$sitzung" ] || { GRUND="Installationssitzung ließ sich nicht anlegen: $ausgabe"; return 1; }
  SITZ_I[$i]="$sitzung"
  ausgabe=$(handy pm install-write -S "$groesse" "$sitzung" base.apk "$ZWISCHENLAGER")
  handy rm -f "$ZWISCHENLAGER" >/dev/null
  echo "$ausgabe" | grep -q '^Success' || { GRUND="APK ließ sich nicht in die Sitzung schreiben: $ausgabe"; return 1; }
  if [ -n "$teil" ]; then
    _delta_voll "$ADB_BIN" "$GERAET" "$teil" "$ZWISCHENLAGER" || { GRUND="Pflicht-Teil ließ sich nicht aufs Handy laden"; return 1; }
    ausgabe=$(handy pm install-write -S "$teil_groesse" "$sitzung" freigabe.apk "$ZWISCHENLAGER")
    handy rm -f "$ZWISCHENLAGER" >/dev/null
    echo "$ausgabe" | grep -q '^Success' || { GRUND="Pflicht-Teil ließ sich nicht in die Sitzung schreiben: $ausgabe"; return 1; }
  fi
  return 0
}

# Schließt die Sitzung der APK Nr. $1 ab. Rückgabe 1 mit Grund in GRUND.
schliesse_ab() {
  local i=$1 ausgabe
  GRUND=""
  # Nach einem Verbindungsabriss kann die Adresse wechseln (WLAN, Tunnel); die Sitzung gilt aber nur auf diesem Gerät.
  if ! verbinde_geduldig; then
    if verbinde; then GRUND="anderes Gerät verbunden, Sitzung gehört zu $SERIE"; else GRUND="Gerät ($ZIEL) nicht erreichbar"; fi
    return 1
  fi
  ausgabe=$(handy pm install-commit "${SITZ_I[$i]}")
  echo "$ausgabe" | tail -1
  if echo "$ausgabe" | grep -q '^Success'; then
    STAND_I[$i]=installiert
    delta_merken "${APK_I[$i]}" "${PAKET_I[$i]}"
    # Samsung startet Jarvis nach dem Update nicht immer von selbst (war die App vorn, fehlten Dienst und Verbindung bis zum
    # nächsten Öffnen): den Prozess wecken. Ältere Fassungen kennen die Aktion nicht, dann passiert nichts.
    [ "${PAKET_I[$i]}" = "$JARVIS" ] && handy am broadcast -a de.frank.jarvis.AUFWACHEN -p "$JARVIS" >/dev/null
    return 0
  fi
  GRUND="Installation gescheitert: $(echo "$ausgabe" | tail -1)"
  return 1
}

# Schließt alle vorbereiteten Sitzungen ab, Jarvis zuletzt (sein Update beendet Jarvis und damit das Fenster).
# $1 = ohne_jarvis: Jarvis nicht installieren (Fenster kam nicht, Jarvis nie ohne Frage), $2 = dessen Grund.
installiere_alle() {
  local runde i ist_j
  if [ -z "$SAMMEL" ]; then
    [ "${1:-}" = ohne_jarvis ] && [ "${PAKET_I[0]}" = "$JARVIS" ] && ende fehler "$2"
    schliesse_ab 0 && ende installiert "$GERAET"
    ende fehler "$GRUND"
  fi
  for runde in andere jarvis; do
    i=0
    while [ $i -lt "$N" ]; do
      ist_j=andere; [ "${PAKET_I[$i]}" = "$JARVIS" ] && ist_j=jarvis
      if [ "${STAND_I[$i]}" = bereit ] && [ "$ist_j" = "$runde" ]; then
        if [ "${1:-}" = ohne_jarvis ] && [ "${PAKET_I[$i]}" = "$JARVIS" ]; then
          STAND_I[$i]=fehler; GRUND_I[$i]="$2"
        elif schliesse_ab $i; then
          echo "${NAME_I[$i]}: installiert"
        else
          STAND_I[$i]=fehler; GRUND_I[$i]="$GRUND"
          echo "${NAME_I[$i]}: nicht installiert ($GRUND)"
        fi
      fi
      i=$((i + 1))
    done
  done
  sammel_ende
}

# Je APK eine Ergebniszeile, dann der Gesamtstatus (installiert nur, wenn alle gelungen sind).
sammel_ende() {
  local i=0 gut=0 fehlt=""
  while [ $i -lt "$N" ]; do
    # „Ergebnis: …“ für Menschen und den Jarvis-Hook, JARVIS_INSTALL_ERGEBNIS für auf-beide.sh.
    if [ "${STAND_I[$i]}" = installiert ]; then
      echo "Ergebnis: ${NAME_I[$i]}${VNAME_I[$i]:+ ${VNAME_I[$i]}} installiert"
      echo "JARVIS_INSTALL_ERGEBNIS $((i + 1)) installiert"; gut=$((gut + 1))
    else
      echo "Ergebnis: ${NAME_I[$i]}${VNAME_I[$i]:+ ${VNAME_I[$i]}} nicht installiert (${GRUND_I[$i]:-ohne Grund})"
      echo "JARVIS_INSTALL_ERGEBNIS $((i + 1)) fehler (${GRUND_I[$i]:-nicht installiert})"
      fehlt="${fehlt:+$fehlt, }${NAME_I[$i]}"
    fi
    i=$((i + 1))
  done
  [ "$gut" -eq "$N" ] && ende installiert "$GERAET"
  ende fehler "$gut von $N installiert, nicht: $fehlt"
}

# Eine ausdrücklich genannte Adresse muss zum Ziel passen: Sonst landete die APK stillschweigend auf dem anderen Gerät.
if [ -n "$GERAET" ] && [ -n "$ZIEL_SERIE" ] && [ "$("$ADB_BIN" -s "$GERAET" get-state 2>/dev/null)" = device ] && ! ist_ziel "$GERAET"; then
  ende fehler "Die Adresse $GERAET gehört laut geraete.json nicht zum Ziel '$ZIEL'. Das gemeinte Gerät mit --ziel handy oder --ziel tablet nennen."
fi
verbinde || ende fehler "Gerät ($ZIEL) nicht erreichbar, adb-wlan schon versucht"
SERIE=$(handy getprop ro.serialno)
JV="$(handy dumpsys package "$JARVIS" | sed -n 's/.*versionCode=\([0-9]*\).*/\1/p' | head -1)"

# Mehrere APKs, aber Jarvis am Gerät kennt die Sammelfrage noch nicht (ist aber da und hat das Fenster): je APK nacheinander
# mit der bisherigen Einzelfrage, statt alle Namen in einen Einzelsatz zu zwängen.
if [ -n "$SAMMEL" ] && [ -n "$JV" ] && [ "$JV" -lt "$SAMMEL_AB" ]; then
  echo "Jarvis am Gerät ($JV) kennt die Sammelfrage noch nicht, frage je App einzeln."
  # Jarvis zuletzt: Sein Update beendet Jarvis und damit das Fenster für die übrigen Apps.
  # Die Sperre nimmt jeder Einzellauf selbst; zwischen zwei Apps kann eine andere Sitzung dazwischenkommen (wartet dann nur).
  REIHE=""
  I=0; while [ $I -lt "$N" ]; do [ "${PAKET_I[$I]}" != "$JARVIS" ] && REIHE="$REIHE $I"; I=$((I + 1)); done
  I=0; while [ $I -lt "$N" ]; do [ "${PAKET_I[$I]}" = "$JARVIS" ] && REIHE="$REIHE $I"; I=$((I + 1)); done
  for I in $REIHE; do
    if [ "${STAND_I[$I]}" = bereit ]; then
      # Zeile für Zeile durchreichen (der Lauf-Wächter erkennt „Overlay geöffnet …“ als absichtliches Warten). Die Statuszeile
      # des Einzellaufs wird zur Ergebniszeile: „JARVIS_INSTALL_STATUS=fehler“ mitten im Lauf hielte er für dessen Ende.
      AUS=""
      while IFS= read -r ZEILE; do
        ZEILE="${ZEILE%$'\r'}"
        case "$ZEILE" in JARVIS_INSTALL_STATUS=*) AUS="$ZEILE" ;; *[![:space:]]*) echo "$ZEILE" ;; esac
      # Der Schnappschuss vom Start, nicht der Baupfad: Ein paralleler Bau hat sonst minutenlang Zeit, ihn auszutauschen.
      done < <(bash "$0" "${APK_I[$I]}" --ziel "$ZIEL" -s "$GERAET" </dev/null 2>&1)
      case "$AUS" in
        JARVIS_INSTALL_STATUS=installiert*) STAND_I[$I]=installiert ;;
        *) STAND_I[$I]=fehler; GRUND_I[$I]="$(echo "$AUS" | sed -n 's/^JARVIS_INSTALL_STATUS=fehler (\(.*\))$/\1/p')"; [ -n "${GRUND_I[$I]}" ] || GRUND_I[$I]="Lauf abgebrochen" ;;
      esac
      # Die Einzelläufe können die Adresse gewechselt haben.
      verbinde >/dev/null 2>&1
    fi
  done
  sammel_ende
fi

I=0
while [ $I -lt "$N" ]; do
  if [ "${STAND_I[$I]}" = bereit ]; then
    # Erstinstallation oder Update: Nur so nennt das Fenster den richtigen Satz.
    handy pm path "${PAKET_I[$I]}" | grep -q '^package:' || ERST_I[$I]=true
    # Diese Zeile liest auch der Jarvis-Hook (Meldung „📲 Auf dem Handy installiert …: <Name> <Version>“).
    echo "App: ${NAME_I[$I]}${VNAME_I[$I]:+ ${VNAME_I[$I]}} (${PAKET_I[$I]}), $([ "${ERST_I[$I]}" = true ] && echo Erstinstallation || echo Update)"
  fi
  I=$((I + 1))
done
nimm_sperre
BEREIT=0
I=0
while [ $I -lt "$N" ]; do
  if [ "${STAND_I[$I]}" = bereit ]; then
    if bereite_vor $I; then
      BEREIT=$((BEREIT + 1))
    else
      [ -z "$SAMMEL" ] && ende fehler "$GRUND"
      STAND_I[$I]=fehler; GRUND_I[$I]="$GRUND"
      echo "${NAME_I[$I]}: nicht vorbereitet ($GRUND)"
    fi
    frische_sperre
  fi
  I=$((I + 1))
done
[ "$BEREIT" -gt 0 ] || sammel_ende

KENNUNG="$(date +%s)-$$"
handy rm -f "$ANTWORT" >/dev/null
# Namen und Erstinstallation der vorbereiteten Apps; im Fenster genau diese.
NAMEN=""; ERSTE=""; NUR_ANDERE=1
I=0
while [ $I -lt "$N" ]; do
  if [ "${STAND_I[$I]}" = bereit ]; then
    NAMEN="${NAMEN:+$NAMEN|}${NAME_I[$I]}"
    [ "${ERST_I[$I]}" = true ] && ERSTE="${ERSTE}1" || ERSTE="${ERSTE}0"
    [ "${PAKET_I[$I]}" = "$JARVIS" ] && NUR_ANDERE=""
    EINZEL=$I
  fi
  I=$((I + 1))
done
# Namen der vorbereiteten Apps außer Jarvis (Jarvis wird nie ohne Frage installiert, wenn das Fenster versagt).
ohne_frage_namen() {
  local i=0 n=""
  while [ $i -lt "$N" ]; do
    [ "${STAND_I[$i]}" = bereit ] && [ "${PAKET_I[$i]}" != "$JARVIS" ] && n="${n:+$n, }${NAME_I[$i]}"
    i=$((i + 1))
  done
  echo "$n"
}
# Für andere Apps braucht es Jarvis ab 1.8.977 (versionCode 988): Ältere Fassungen nennten sonst „Jarvis“ statt der App.
if [ -n "$NUR_ANDERE" ] && { [ -z "$JV" ] || [ "$JV" -lt "$FENSTER_NAME_AB" ]; }; then
  echo "Jarvis am Gerät ist zu alt oder fehlt (${JV:-keins}), installiere $(echo "$NAMEN" | sed 's/|/, /g') ohne Rückfrage."
  installiere_alle
fi

if [ "$BEREIT" -gt 1 ]; then
  START=$(handy am start-foreground-service -n "$FENSTER" --es kennung "$KENNUNG" --es apps "'$NAMEN'" --es erst_je "$ERSTE")
else
  START=$(handy am start-foreground-service -n "$FENSTER" --es kennung "$KENNUNG" --es app "'${NAME_I[$EINZEL]}'" --ez erst "${ERST_I[$EINZEL]}")
fi
if echo "$START" | grep -q "Not found"; then
  # Jarvis fehlt am Gerät oder kennt das Overlay noch nicht: nur dann ohne Rückfrage.
  echo "Jarvis am Gerät hat das Installationsfenster nicht, installiere ohne Rückfrage."
  installiere_alle
fi
echo "$START" | grep -q "^Error" && ende fehler "Overlay ließ sich nicht öffnen: $(echo "$START" | grep -m1 '^Error')"
FRAGE_OFFEN=1

START_T=$(date +%s)
MELDUNG_BIS=$(( START_T + MELDEFRIST_S ))
BIS=""
WAHL=""
while :; do
  JETZT=$(date +%s)
  [ -n "$BIS" ] && [ "$JETZT" -ge "$BIS" ] && break
  if [ -z "$BIS" ] && [ "$JETZT" -ge "$MELDUNG_BIS" ]; then
    # Erst neu verbinden und die Datei noch einmal lesen: Ein kurzer Abriss sähe sonst aus wie ein fehlendes Fenster,
    # und andere Apps würden ohne Frage installiert, obwohl das Fenster offen ist und vielleicht schon eine Zeit gewählt wurde.
    verbinde_geduldig || ende fehler "Gerät nach dem Öffnen der Frage nicht mehr erreichbar, nicht installiert"
    ZEILE=$(handy cat "$ANTWORT")
    case "$ZEILE" in
      "$KENNUNG offen")
        # Das Fenster öffnete frühestens mit dem Start: Seine Frist endet spätestens WARTEZEIT_S danach.
        BIS=$(( START_T + WARTEZEIT_S ))
        [ "$BIS" -gt "$(date +%s)" ] || BIS=$(date +%s)
        echo "Overlay geöffnet, warte auf Antwort ..."
        continue ;;
      "$KENNUNG "[0-5]) WAHL="${ZEILE#* }"; FRAGE_OFFEN=""; break ;;
    esac
    # Andere Apps dürfen nicht an einem hängenden Jarvis scheitern (abgeglichene Apps brauchen gleiche Fassungen).
    [ -n "$NUR_ANDERE" ] || [ -n "$SAMMEL" ] || ende fehler "Overlay hat sich nicht gemeldet, nicht installiert"
    echo "Jarvis-Fenster hat sich nicht gemeldet, installiere $(ohne_frage_namen) ohne Rückfrage."
    installiere_alle ohne_jarvis "Overlay hat sich nicht gemeldet, nicht installiert"
  fi
  ZEILE=$(handy cat "$ANTWORT")
  case "$ZEILE" in
    "$KENNUNG offen")
      if [ -z "$BIS" ]; then
        BIS=$(( JETZT + WARTEZEIT_S ))
        echo "Overlay geöffnet, warte auf Antwort ..."
      fi ;;
    "$KENNUNG fehler")
      FRAGE_OFFEN=""
      [ -n "$NUR_ANDERE" ] || [ -n "$SAMMEL" ] || ende fehler "Overlay konnte nicht erscheinen, nicht installiert"
      echo "Jarvis-Fenster konnte nicht erscheinen, installiere $(ohne_frage_namen) ohne Rückfrage."
      installiere_alle ohne_jarvis "Overlay konnte nicht erscheinen, nicht installiert" ;;
    "$KENNUNG "*) WAHL="${ZEILE#* }"; FRAGE_OFFEN=""; break ;;
  esac
  sleep 0.2
done

# Keine Antwort gelesen: Ein Verbindungsabriss während der Frist darf eine gewählte Zeit nie überspringen. Deshalb vor dem
# automatischen Start neu verbinden und die Antwortdatei noch einmal lesen (das Fenster schreibt sie, auch wenn wir gerade
# nichts lesen konnten). Erst wenn sie wirklich nichts enthält, gilt „keine Antwort“.
if [ -z "$WAHL" ]; then
  verbinde_geduldig || ende fehler "Gerät nach der Frage nicht mehr erreichbar, nicht installiert"
  ZEILE=$(handy cat "$ANTWORT")
  case "$ZEILE" in "$KENNUNG "[0-5]) WAHL="${ZEILE#* }" ;; esac
  # Das Fenster schließt sich mit der Frist selbst; ein Tipp danach zählt dort nicht mehr.
  FRAGE_OFFEN=""
fi

case "$WAHL" in
  "") echo "Keine Antwort: installiere jetzt." ;;
  0) echo "Gewählt: Sofort" ;;
  [1-5])
    echo "Gewählt: in $WAHL Minute(n), Installation um $(date -v+"${WAHL}"M +%H:%M 2>/dev/null || date -d "+$WAHL minutes" +%H:%M) Uhr"
    # In Schritten warten und dabei die Sperre frisch halten; ein kurzer Abriss währenddessen ist kein Fehler.
    REST=$(( WAHL * 60 ))
    while [ "$REST" -gt 0 ]; do
      S=60; [ "$REST" -lt 60 ] && S=$REST
      sleep "$S"; REST=$(( REST - S ))
      verbinde >/dev/null 2>&1 && frische_sperre
    done ;;
  *) ende fehler "unbekannte Antwort: $WAHL" ;;
esac
installiere_alle
