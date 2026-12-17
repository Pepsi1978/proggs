#!/bin/bash
# Übersetzt die App-Quellen mit Tests/main.swift statt der App und führt die Prüfungen aus (rund 20 s, nichts installiert).
# Exit 0 = alles grün. Aufruf: bash tools/test.sh [--dialog]
set -euo pipefail
cd "$(dirname "$0")/.."
[ -x /Library/Developer/CommandLineTools/usr/bin/swiftc ] && export DEVELOPER_DIR=/Library/Developer/CommandLineTools
ORDNER="$(mktemp -d "${TMPDIR:-/tmp}/uz-test.XXXXXX")"
trap 'rm -rf "$ORDNER"' EXIT
QUELLEN=()
while IFS= read -r datei; do QUELLEN+=("$datei"); done < <(find UpdaterZentrale -name '*.swift' ! -name main.swift)
swiftc -o "$ORDNER/test" -target arm64-apple-macos13.0 -sdk "$(xcrun --show-sdk-path)" -Onone "${QUELLEN[@]}" Tests/main.swift
"$ORDNER/test" "$@"
