#!/bin/bash
# frei_netz.sh <modell> <thema> <auftrag.md> [dateien …]: kostenlose Helfer MIT Websuche, nur für Recherchen (30.12.2026). Offen sind allein websearch und webfetch; Befehle, Schreiben und fremde Ordner bleiben gesperrt.
# Weil Netz offen ist, kommen ausschließlich Recherche-Beschreibungen (Zwischenspeicher/recherche_*/*.md) mit, nie Quelltext, Bilder oder Angaben zu Personen. Nur kostenlose Modelle, Schlüssel nur zur Laufzeit, nie ausgeben
W=$(cygpath -u "${FREI_ORDNER:-D:/freie_helfer}"); M=$1; C=$W/xdg_config_netz; case "$M" in hy4-flash-free|muse-ember-1.1-free|deepseek-v4.1-flash-free|mimo-v2.6-flash-free) V="opencode/$M";; glm-5.3-free) V="openrouter/z-ai/glm-5.3:free"; [ -e $W/schlange/PAUSE_GLM ] && { echo "HALT: PAUSE_GLM"; exit 1; };; *) echo "HALT: Modell nicht freigegeben"; exit 1;; esac
for s in bash edit external_directory task; do grep -q "\"$s\": \"deny\"" $C/opencode/opencode.json || { echo "HALT: Sperre $s fehlt"; exit 1; }; done
T=$2; O=$W/netz_$T/$M; A=$(cat "$3") || exit 1; shift 3; mkdir -p "$O" "$W/antworten" "$W/daten/$M"
for f in "$@"; do case "$f" in *..*) echo "HALT: $f"; exit 1;; */recherche_*/*.md) grep -qi "@gmail\|sk-or-\|sk-ant" "$f" && { echo "HALT: persönliche Angabe in $f"; exit 1; }; cp "$f" "$O/" || exit 1;; *) echo "HALT: $f darf bei offenem Netz nicht mit"; exit 1;; esac; done; cd "$O" || exit 1
for v in $(env | grep -o '^CLAUDE[A-Z_]*\|^AI_AGENT\|^NO_COLOR\|^OPENCODE[A-Z_]*\|^[A-Z_]*API_KEY\|^[A-Z_]*TOKEN'); do unset $v; done
export XDG_DATA_HOME="$(cygpath -w $W/daten/$M)" XDG_CONFIG_HOME="$(cygpath -w $C)" OPENCODE_ENABLE_EXA=1; S=$(date +%s)
[ "$M" = glm-5.3-free ] && export OPENROUTER_API_KEY=$(grep -a -o 'sk-or-v1-[A-Za-z0-9]\{20,\}' ~/SK/ClaudeCodeOpenRouter/openrouter.key | head -1)
timeout ${ZEIT:-1500} opencode run --pure -m "$V" --title "Auftrag" "$A" > "$W/antworten/${T}_$M.md" 2> "$W/antworten/${T}_$M.log"; echo "$M $T Ende $? nach $(( $(date +%s)-S )) s, $(wc -c < "$W/antworten/${T}_$M.md") Zeichen"
