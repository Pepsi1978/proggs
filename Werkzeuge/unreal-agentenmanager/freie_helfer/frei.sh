#!/bin/bash
# frei.sh <modell> <thema> <auftrag.md> [dateien …]: kostenlose Helfer über OpenCode. Modelle: hy4-flash-free, muse-ember-1.1-free, deepseek-v4.1-flash-free, mimo-v2.6-flash-free
# EINGESPERRT (ohne Sperre lesen sie eigenmächtig im Projektordner): eigener Ordner mit Kopien, dazu Verbot für Befehle, Schreiben, Netz und fremde Ordner (<FREI_ORDNER>/xdg_config/opencode/opencode.json). Nie --auto, nie --share, keine Schlüssel in der Umgebung
W=$(cygpath -u "${FREI_ORDNER:-D:/freie_helfer}"); case "$1" in hy4-flash-free|muse-ember-1.1-free|deepseek-v4.1-flash-free|mimo-v2.6-flash-free) ;; *) echo "HALT: Modell nicht freigegeben"; exit 1;; esac
grep -q '"bash": "deny"' $W/xdg_config/opencode/opencode.json && grep -q '"external_directory": "deny"' $W/xdg_config/opencode/opencode.json || { echo "HALT: Sperre fehlt"; exit 1; }
M=$1; O=$W/$2/$M; A=$(cat "$3") || exit 1; shift 3; mkdir -p "$O" "$W/antworten"; for f in "$@"; do case "$f" in *Kennzeichen*|*kennz*|*/SK/*|*.env*|*.jpg|*.png|*.wav|*.mp4) echo "HALT: $f darf nicht zu den freien Helfern"; exit 1;; esac; cp "$f" "$O/" || exit 1; done
cd "$O" || exit 1; for v in $(env | grep -o '^CLAUDE[A-Z_]*\|^AI_AGENT\|^NO_COLOR\|^OPENCODE[A-Z_]*\|^[A-Z_]*API_KEY\|^[A-Z_]*TOKEN'); do unset $v; done
mkdir -p "$W/daten/$M"; export XDG_DATA_HOME="$(cygpath -w $W/daten/$M)"      # je Modell eine eigene Datenbank, sonst „database is locked“
export XDG_CONFIG_HOME="$(cygpath -w $W/xdg_config)"; T=$(date +%s); timeout ${ZEIT:-600} opencode run --pure -m "opencode/$M" --title "Auftrag" "$A" > "$W/antworten/$(basename $(dirname "$O"))_$M.md" 2> "$W/antworten/$(basename $(dirname "$O"))_$M.log"; echo "$M Ende $? nach $(( $(date +%s)-T )) s → $W/antworten/$(basename $(dirname "$O"))_$M.md"
