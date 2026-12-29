#!/bin/bash
# Vorspann für jede bash-Kette der Vorprüfung (kette_umbau.py setzt ihn davor): Schreiben geht in den Schattenordner, Lesen nimmt zuerst den Schatten. SCHATTEN, KHIER (Ordner der Prüfung), KAUF (Liste der Unreal-Aufrufe) kommen aus der Umgebung.
# Die Schreibsperre allein verhindert keine Prozessstarts. Nur umgebaute Ketten zulassen.
SPERRPY="$KHIER/sperrpy.sh"
_p(){ local p=${1//\\//} a=() q; case "$p" in /dev/*) REPLY=$p; return 1;; /[a-zA-Z]/*) p="${p:1:1}:${p:2}";; [a-zA-Z]:/*) ;; /*) REPLY=$p; return 1;; *) p="$PWD/$p"; p="${p:1:1}:${p:2}";; esac
 local IFS=/; set -f; for q in $p; do case "$q" in ''|.) ;; ..) [ ${#a[@]} -gt 1 ] && unset "a[$((${#a[@]}-1))]";; *) a+=("$q");; esac; done; set +f; p="${a[*]}"; REPLY="${p^}"; }
_sp(){ _p "$1" || return 1; case "${REPLY,,}" in "${SCHATTEN,,}"|"${SCHATTEN,,}"/*) ;; *) REPLY="$SCHATTEN/${REPLY:0:1}${REPLY:2}";; esac; }      # Ort im Schatten
_sr(){ local w=$1 e; _p "$w" || return 0; e=$REPLY; _sp "$w"; w=$REPLY; command mkdir -p "${w%/*}"; if builtin [ "${2-}" = a ] && ! builtin [ -e "$w" ] && builtin [ -f "$e" ]; then command cp "$e" "$w"; fi; builtin [ -e "$w.__weg__" ] && command rm "$w.__weg__"; REPLY=$w; }      # zum Schreiben vorbereiten
_lr(){ local e=$1; case "$e" in ''|-*) REPLY=$e; return;; esac; if _sp "$e"; then if builtin [ -e "$REPLY" ] && ! builtin [ -d "$REPLY" -a -e "$e" ]; then return; fi; builtin [ -e "$REPLY.__weg__" ] && return; fi; REPLY=$e; }      # zum Lesen
_S(){ _sr "$@"; printf %s "$REPLY"; }; _L(){ _lr "$1"; printf %s "$REPLY"; }
_ab(){ A=(); local x; for x; do case "$x" in -*|*[\*\|\$\^\(\)\ ]*) A+=("$x");; *) _lr "$x"; A+=("$REPLY");; esac; done; }
for _b in grep egrep fgrep cat head tail cut awk wc sort uniq diff cmp comm paste od md5sum sha1sum sha256sum stat ls iconv xxd; do eval "$_b(){ local A; _ab \"\$@\"; command $_b \"\${A[@]}\"; }"; done
sed(){ local A x i=; for x; do case "$x" in -i*|-[a-zA-Z]*i*|--in-place*) i=1;; esac; done; if builtin [ -n "$i" ]; then for x; do builtin [ -f "$x" ] && _sr "$x" a; done; fi; _ab "$@"; command sed "${A[@]}"; }
function [ { local a=("$@") i; for((i=0;i<${#a[@]}-1;i++)); do case "${a[i]}" in -[efdsrxLh]) builtin [ $((i+1)) -lt $((${#a[@]}-1)) ] && { _lr "${a[i+1]}"; a[i+1]=$REPLY; };; -nt|-ot) _lr "${a[i-1]}"; a[i-1]=$REPLY; _lr "${a[i+1]}"; a[i+1]=$REPLY;; esac; done; builtin [ "${a[@]}"; }
test(){ [ "$@" ]; }
tee(){ local A=() x a=; for x; do case "$x" in -a) a=a; A+=(-a);; -*) A+=("$x");; *) _sr "$x" $a; A+=("$REPLY");; esac; done; command tee "${A[@]}"; }
touch(){ local x; for x; do case "$x" in -*) ;; *) _sr "$x" a; command touch "$REPLY";; esac; done; }
mkdir(){ local x; for x; do case "$x" in -*) ;; *) _sp "$x" && command mkdir -p "$REPLY";; esac; done; return 0; }
cp(){ "$SPERRPY" "$KHIER/schein.py" cp "$@"; }; mv(){ "$SPERRPY" "$KHIER/schein.py" mv "$@"; }; rm(){ "$SPERRPY" "$KHIER/schein.py" rm "$@"; }; rmdir(){ :; }; ln(){ echo "VORPRÜFUNG: gesperrt: ln $*"; return 1; }
python(){ "$SPERRPY" "$@"; }; python3(){ "$SPERRPY" "$@"; }; py(){ "$SPERRPY" "$@"; }
ue_schein(){ printf '%s\t%s\n' "$1" "$2" >> "$KAUF"; local f="$SCHATTEN/antwort/${2//[^A-Za-z0-9_]/_}"; if builtin [ -f "$f" ]; then echo "[00:00:00] $2 $(command cat "$f")"; else echo "[00:00:00] $2 fertig: 'ok'"; fi; }; blender_schein(){ echo "OK Teile"; }
_weg(){ echo "VORPRÜFUNG: $1 übersprungen"; echo "$1" >> "$SCHATTEN/uebersprungen.txt"; }
_KT=0; _umbau(){ _KT=$((_KT+1)); REPLY="$SCHATTEN/kette/$BASHPID.$RANDOM.$_KT.sh"; command mkdir -p "$SCHATTEN/kette"; KETTE_ZU="$REPLY" "$KPY" -X utf8 -B "$KHIER/kette_umbau.py" "$1" "$PWD" || { echo "VORPRÜFUNG: Kette $1 nicht lesbar"; return 1; }; }
bash(){ local a=(); while builtin [ $# -gt 0 ]; do case "$1" in -n) command bash "$@"; return;; -c) shift; _weg "bash -c ${1:0:80}"; return 0;; -*) a+=("$1"); shift;; *) break;; esac; done; builtin [ $# -eq 0 ] && { echo "VORPRÜFUNG: bash ohne Datei nicht nachgespielt"; return 0; }
 case "$1" in *ue_lang.sh) shift; ue_schein "$@"; return;; *neustart*.sh) _weg "$1"; return 0;; esac; local f=$1; shift; _umbau "$f" || return 1; command bash "${a[@]}" "$REPLY" "$@"; }      # verschachtelte Skripte: gleich umgebaut, im selben Schatten
sh(){ bash "$@"; }
_QUELLE=; _q(){ _umbau "$1"; _QUELLE=$REPLY; }
for _b in cl.exe cl link.exe msbuild dotnet dxc dxc.exe taskkill powershell pwsh cmd curl git start explorer net sc reg schtasks robocopy xcopy; do
    eval "$_b(){ _weg $_b; }"
    case "$_b" in *.exe) ;; *) eval "$_b.exe(){ _weg $_b.exe; }";; esac
done; unset _b
