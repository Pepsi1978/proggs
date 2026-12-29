#!/bin/bash
# partner.sh <astra|neon> <thema> <nachricht.md> [neu] [--grenze Minuten] [--trocken]
# Auftrag an eine Partner-KI (Astra über codex, Neon über agy), beide immer in Denkstufe xhigh. Je Thema ein eigener Ordner <Zwischenspeicher>/<partner>_<thema> mit eigener Sitzung, die jeder weitere Aufruf fortsetzt; mehrere Themen laufen gleichzeitig.
# Immer im Hintergrund starten (run_in_background). Antwort: antwort_<nachricht>.md im Themenordner. Alles Weitere in partner.py
exec python -u -X utf8 "$(cygpath -m "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)")/partner.py" "$@"
