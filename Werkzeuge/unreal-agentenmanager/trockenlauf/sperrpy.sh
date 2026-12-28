#!/bin/bash
# Python zum Schein: alles, was geschrieben wird, landet im Schattenordner
case "$1" in *schein.py) exec "$KPY_ZIEL" -X utf8 -B "$@";; esac
exec "$KPY_ZIEL" -X utf8 -B "$KHIER/spiel_sperre.py" "$@"
