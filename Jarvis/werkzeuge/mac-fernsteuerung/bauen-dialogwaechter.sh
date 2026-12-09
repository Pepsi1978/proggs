#!/bin/zsh
# Baut nur den Dialogwächter (dialogwaechter.swift) nach ~/Library/Application Support/JarvisFernsteuerung/jarvis-dialogwaechter.
# Ein laufender Wächter merkt die neue Fassung selbst und startet über die Schleife in starten.command neu; die Fernsteuerung bleibt unberührt.
set -e
cd "${0:A:h}"
ziel="$HOME/Library/Application Support/JarvisFernsteuerung"
mkdir -p "$ziel"
swiftc -O -swift-version 5 dialogwaechter.swift -o "$ziel/jarvis-dialogwaechter.neu"
codesign -f -s "Frank Local Dev" -i de.frank.jarvis.dialogwaechter "$ziel/jarvis-dialogwaechter.neu" 2>/dev/null || codesign -f -s - "$ziel/jarvis-dialogwaechter.neu"
mv -f "$ziel/jarvis-dialogwaechter.neu" "$ziel/jarvis-dialogwaechter"
echo "gebaut: $ziel/jarvis-dialogwaechter"
