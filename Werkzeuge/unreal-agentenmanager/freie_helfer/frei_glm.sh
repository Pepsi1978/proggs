#!/bin/bash
# frei_glm.sh <thema> <auftrag.md> [dateien …]: GLM 5.3 (kostenlos, Decart über OpenRouter) über OpenCode, eingesperrt wie frei.sh. Direkte Anfragen (frei_glm.py) bekommen 429, OpenCode wird angenommen (30.12.2026). Nur „:free“. Der Schlüssel steht nur in der Umgebung dieses einen Laufs.
W=$(cygpath -u "${FREI_ORDNER:-D:/freie_helfer}"); M=glm-5.3-free; [ -e $W/schlange/PAUSE_GLM ] && { echo "HALT: PAUSE_GLM"; exit 1; }
grep -q '"bash": "deny"' $W/xdg_config/opencode/opencode.json && grep -q '"external_directory": "deny"' $W/xdg_config/opencode/opencode.json || { echo "HALT: Sperre fehlt"; exit 1; }
T=$1; O=$W/$T/$M; A=$(cat "$2") || exit 1; shift 2; mkdir -p "$O" "$W/antworten" "$W/daten/$M"; for f in "$@"; do case "$f" in *ennz*|*/SK/*|*.env*|*.jpg|*.png|*.wav|*.mp4) echo "HALT: $f gesperrt"; exit 1;; esac; cp "$f" "$O/" || exit 1; done; cd "$O" || exit 1
for v in $(env | grep -o '^CLAUDE[A-Z_]*\|^AI_AGENT\|^NO_COLOR\|^OPENCODE[A-Z_]*\|^[A-Z_]*API_KEY\|^[A-Z_]*TOKEN'); do unset $v; done
export XDG_DATA_HOME="$(cygpath -w $W/daten/$M)" XDG_CONFIG_HOME="$(cygpath -w $W/xdg_config)"; S=$(date +%s)
OPENROUTER_API_KEY=$(grep -a -o 'sk-or-v1-[A-Za-z0-9]\{20,\}' ~/SK/ClaudeCodeOpenRouter/openrouter.key | head -1) timeout ${ZEIT:-900} opencode run --pure -m "openrouter/z-ai/glm-5.3:free" --title "Auftrag" "$A" > "$W/antworten/${T}_$M.md" 2> "$W/antworten/${T}_$M.log"; echo "glm $T Ende $? nach $(( $(date +%s)-S )) s, $(wc -c < "$W/antworten/${T}_$M.md") Zeichen"
