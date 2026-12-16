#!/bin/bash
# Kernprüfung des CAD-Ports: baut nur Sources/Cad/*.swift (reines Foundation, ohne Sources/Cad/Skill mit den App-Teilen) zu einem
# Kommandozeilenprogramm, führt die Beispielteile aus PassprobeTest.kt und CadKernTest.kt durch und prüft die erzeugte 3MF mit `unzip -t`.
# Aufruf: bash tools/cad-selbsttest.sh
set -e
export DEVELOPER_DIR=/Library/Developer/CommandLineTools
PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ARBEIT="$(mktemp -d "${TMPDIR:-/tmp}/cad-selbsttest.XXXXXX")"
trap 'rm -rf "$ARBEIT"' EXIT
# Einstieg außerhalb von Sources/: build.sh baut dort alles mit -parse-as-library neben dem @main der App.
printf 'import Foundation\nlet ziel = URL(fileURLWithPath: CommandLine.arguments[1])\nexit(Cad.Selbsttest.ausfuehren(dreiMf: ziel) ? 0 : 1)\n' > "$ARBEIT/main.swift"
DATEIEN=()
while IFS= read -r f; do DATEIEN+=("$f"); done < <(find "$PROJECT_DIR/Sources/Cad" -path "$PROJECT_DIR/Sources/Cad/Skill" -prune -o -name '*.swift' -print | sort)
swiftc -Onone -target arm64-apple-macos26.0 -sdk "$(xcrun --show-sdk-path)" -o "$ARBEIT/cad-selbsttest" "${DATEIEN[@]}" "$ARBEIT/main.swift"
"$ARBEIT/cad-selbsttest" "$ARBEIT/passprobe.3mf"
unzip -t "$ARBEIT/passprobe.3mf"
echo "=== CAD-Selbsttest grün ==="
