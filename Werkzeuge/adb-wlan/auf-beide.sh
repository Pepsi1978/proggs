#!/usr/bin/env bash
# Installiert eine APK auf Handy UND Tablet (jeweils über die feste Seriennummer aus geraete.json, Netz vor Kabel).
# Standardweg für jede App-Installation (Profilregel „Android-Installation über WLAN“): Was fürs Handy gilt, gilt
# genauso fürs Tablet, UpdateStation ist nur der Rückweg. Die abgeglichenen Apps brauchen ohnehin auf beiden Geräten
# dieselbe Fassung. Nicht für Jarvis selbst (dafür jarvis-install mit --ziel); Jarvis-APKs werden abgelehnt.
# Windows: mit Git Bash starten ("C:\Program Files\Git\bin\bash.exe"), nie mit WSL-bash.
# Jede Installation läuft über Werkzeuge/jarvis-install: Vor dem Abschluss fragt am jeweiligen Gerät das Jarvis-Fenster mit
# dem App-Namen, wann installiert werden soll (sofort, in 1 bis 5 Minuten, ohne Antwort nach 30 Sekunden).
# Mehrere APKs gehen je Gerät in einem Lauf an jarvis-install: eine gemeinsame Frage mit allen Namen (ab Jarvis 1.8.979),
# die gewählte Zeit gilt für dieses Paket; das Ergebnis wird je APK gemeldet.
# Aufruf: auf-beide.sh <apk> [<apk> …]     Ein nicht erreichbares Gerät wird gemeldet, das andere trotzdem bedient.
# Letzte Zeile AUF_BEIDE_STATUS: fertig (alle Installationen gelungen), teilweise oder fehler.
set -u
# Mac: zusätzlich den adb-Schlüssel des Servers anbieten. Das Tablet zeigt über den Tunnel keine Freigabefrage für neue Rechner,
# kennt aber den Server-Schlüssel (13.11.2026). Wirkt beim Start des adb-Servers; fehlt die Datei, ändert sich nichts.
[ -f "$HOME/SK/Android/adbkey-server" ] && export ADB_VENDOR_KEYS="${ADB_VENDOR_KEYS:-$HOME/SK/Android/adbkey-server}"
export MSYS_NO_PATHCONV=1
HIER="$(cd "$(dirname "$0")" && pwd)"
for K in "${ADB:-}" "${ANDROID_HOME:-}/platform-tools/adb" "$HOME/android-sdk/platform-tools/adb" "$HOME/Library/Android/sdk/platform-tools/adb" "$HOME/Android/Sdk/platform-tools/adb" "${LOCALAPPDATA:-}/Android/Sdk/platform-tools/adb.exe" "$(command -v adb 2>/dev/null)"; do
  [ -n "$K" ] && [ -x "$K" ] && { ADB="$K"; break; }
done
[ -n "${ADB:-}" ] || { echo "AUF_BEIDE_STATUS=fehler (adb nicht gefunden)"; exit 1; }
[ $# -gt 0 ] || { echo "AUF_BEIDE_STATUS=fehler (keine APK genannt)"; exit 2; }
for APK in "$@"; do
  # Jarvis am App-Ordner oder am Dateinamen erkennen, nie am ganzen Pfad: Auf dem Server liegt jede APK unter /home/jarvis/…,
  # das frühere Muster *[Jj]arvis*.apk lehnte dort jede APK ab.
  case "$APK" in */Jarvis/app/*|*\\Jarvis\\app\\*) JARVIS_APK=1 ;; *) JARVIS_APK="" ;; esac
  case "${APK##*[/\\]}" in [Jj]arvis*.apk) JARVIS_APK=1 ;; esac
  [ -n "$JARVIS_APK" ] && { echo "AUF_BEIDE_STATUS=fehler (Jarvis nie hierüber, sondern mit jarvis-install und Ziel handy/tablet: $APK)"; exit 2; }
  [ -f "$APK" ] || { echo "AUF_BEIDE_STATUS=fehler (APK fehlt: $APK)"; exit 2; }
done
# Git Bash: /c/…-Pfade erreichen adb.exe sonst teils unverwandelt („failed to stat /c/…“), daher in Windows-Form.
if command -v cygpath >/dev/null 2>&1; then N=(); for APK in "$@"; do N+=("$(cygpath -m "$APK")"); done; set -- "${N[@]}"; fi
serie() { awk -v g="\"$1\":" '$1==g {drin=1; next} drin && /}/ {exit} drin && $1=="\"serial\":" {gsub(/[",\r]/,"",$2); print $2; exit}' "$HIER/geraete.json"; }
adresse() {
  local s kabel=""
  for s in $("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}'); do
    [ "$("$ADB" -s "$s" shell getprop ro.serialno </dev/null 2>/dev/null | tr -d '[:space:]')" = "$1" ] || continue
    case "$s" in *:[0-9]*) echo "$s"; return ;; esac
    [ -z "$kabel" ] && kabel="$s"
  done
  [ -n "$kabel" ] && echo "$kabel"
}
# Projektname aus dem Pfad (…/<Projekt>/app/build/…), sonst der Dateiname.
bezeichnung() {
  local p="${1//\\//}"
  case "$p" in */app/build/*) p="${p%%/app/build/*}"; echo "${p##*/}" ;; *) basename "$p" ;; esac
}
# Erst ALLE Adressen klären und fehlende Geräte nacheinander neu verbinden: adb-wlan kann den adb-Server neu starten
# und würde sonst eine parallel laufende Installation auf dem anderen Gerät abbrechen.
for G in handy tablet; do
  if [ -z "$(adresse "$(serie $G)")" ]; then
    case "$(uname -s)" in
      MINGW*|MSYS*|CYGWIN*)
        # Windows einheitlich mit pwsh wie jarvis-install.ps1; Windows PowerShell nur, falls pwsh fehlt.
        PS_EXE=$(command -v pwsh 2>/dev/null || command -v powershell.exe 2>/dev/null || echo powershell.exe)
        WLAN_AUS=$("$PS_EXE" -NoProfile -ExecutionPolicy Bypass -File "$(cygpath -w "$HIER/adb-wlan.ps1" 2>/dev/null || echo "$HIER/adb-wlan.ps1")" -Geraet $G </dev/null 2>&1 | tr -d '\r') ;;
      *) WLAN_AUS=$(bash "$HIER/adb-wlan.sh" --geraet $G </dev/null 2>&1 | tr -d '\r') ;;
    esac
    # adb-wlan hat keine STATUS-Zeile, nur Exitcode und „FEHLER: …“: den Grund mit Gerätepräfix melden (ein nacktes
    # „error:“ am Zeilenanfang hielte der Lauf-Wächter für einen Fehler dieses Skripts). Nicht tödlich, das andere Gerät läuft weiter.
    if [ -z "$(adresse "$(serie $G)")" ]; then
      GRUND=$(printf '%s\n' "$WLAN_AUS" | grep -m1 'FEHLER' || printf '%s\n' "$WLAN_AUS" | grep -v '^[[:space:]]*$' | tail -1)
      echo "$G: adb-wlan: ${GRUND:-keine Verbindung}"
    fi
  fi
done
# Nach den Neuverbindungen alle Adressen frisch lesen (ein Server-Neustart kann auch das erste Gerät neu verbunden haben).
ADR_handy=$(adresse "$(serie handy)")
ADR_tablet=$(adresse "$(serie tablet)")
# Beide Geräte gleichzeitig über getrennte Verbindungen. Je Gerät ein Lauf für alle APKs mit einer Frage am Gerät:
# mindestens bis zur Antwort, ohne Antwort 30 Sekunden, mit gewählter Zeit bis zu 5 Minuten länger.
ein_geraet() {
  local G=$1 A=$2; shift 2
  local GUT=0 SCHLECHT=0 APK AUS ERG NR=0
  if [ -z "$A" ]; then echo "$G: nicht erreichbar"; echo "ZAEHLER 0 $#"; return; fi
  # Live mit Geräte-Präfix auf die echte Ausgabe (fd 3), damit der Lauf-Wächter „Overlay geöffnet …“ sofort sieht;
  # gesammelt nur für die Auswertung je APK.
  AUS=""
  while IFS= read -r Z; do
    Z="${Z%$'\r'}"
    case "$Z" in *[![:space:]]*) ;; *) continue ;; esac
    echo "$G: $Z" >&3
    AUS="$AUS$Z
"
  done < <(ADB="$ADB" JARVIS_INSTALL_OHNE_WLAN_NEU=1 bash "$HIER/../jarvis-install/jarvis-install.sh" "$@" --ziel "$G" -s "$A" </dev/null 2>&1)
  AUS="${AUS%
}"
  for APK in "$@"; do
    NR=$((NR + 1))
    if [ $# -eq 1 ]; then
      ERG=$(echo "$AUS" | tail -1)
    else
      # Je APK eine Ergebniszeile; fehlt sie (Lauf früh abgebrochen), gilt die Gesamtzeile.
      ERG=$(echo "$AUS" | sed -n "s/^JARVIS_INSTALL_ERGEBNIS $NR //p" | tail -1)
      [ -n "$ERG" ] || ERG=$(echo "$AUS" | tail -1)
    fi
    echo "$G ($A): $(bezeichnung "$APK") → $ERG"
    case "$ERG" in
      JARVIS_INSTALL_STATUS=installiert*|installiert*) GUT=$((GUT + 1)) ;;
      *INSTALL_FAILED_UPDATE_INCOMPATIBLE*) SCHLECHT=$((SCHLECHT + 1)); echo "$G: andere Signatur installiert – NIE deinstallieren (Datenverlust), siehe best-practices/android/debug-signing.md" ;;
      *) SCHLECHT=$((SCHLECHT + 1)) ;;
    esac
  done
  echo "ZAEHLER $GUT $SCHLECHT"
}
ZWISCHEN=$(mktemp -d)
exec 3>&1
ein_geraet handy "$ADR_handy" "$@" > "$ZWISCHEN/handy" 2>&1 &
ein_geraet tablet "$ADR_tablet" "$@" > "$ZWISCHEN/tablet" 2>&1 &
wait
GUT=0; SCHLECHT=0
for G in handy tablet; do
  grep -v '^ZAEHLER ' "$ZWISCHEN/$G"
  Z=$(grep '^ZAEHLER ' "$ZWISCHEN/$G" | tail -1)
  # Ohne Zählerzeile ist der Lauf für dieses Gerät abgebrochen: alles als nicht installiert werten.
  if [ -n "$Z" ]; then GUT=$((GUT + $(echo "$Z" | cut -d' ' -f2))); SCHLECHT=$((SCHLECHT + $(echo "$Z" | cut -d' ' -f3))); else SCHLECHT=$((SCHLECHT + $#)); fi
done
rm -rf "$ZWISCHEN"
if [ $SCHLECHT -eq 0 ]; then echo "AUF_BEIDE_STATUS=fertig"; exit 0; fi
if [ $GUT -gt 0 ]; then echo "AUF_BEIDE_STATUS=teilweise ($SCHLECHT nicht installiert)"; exit 1; fi
echo "AUF_BEIDE_STATUS=fehler"; exit 1
