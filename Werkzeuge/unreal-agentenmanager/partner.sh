#!/bin/bash
# partner.sh <astra|neon|kimi> <thema> <nachricht.md> [neu] [--grenze Minuten] [--lesen Ordner ...] [--trocken]
# Auftrag an eine Partner-KI: Astra (codex, xhigh), Neon (agy, xhigh) oder Kimi (kimi, kimi-code/k3.2-flash, high, ohne Projektschreibrecht).
# Je Thema ein eigener Ordner <Zwischenspeicher>/<partner>_<thema> mit eigener Sitzung, die jeder weitere Aufruf fortsetzt; mehrere Themen laufen gleichzeitig.
# Immer im Hintergrund starten (run_in_background). Antwort: antwort_<nachricht>.md im Themenordner. Alles Weitere in partner.py
exec python -u -X utf8 "$(cygpath -m "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)")/partner.py" "$@"
