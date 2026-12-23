#!/bin/bash
# Baut Jarvis (macOS) als .app-Bundle – swiftc ohne Xcode-Projekt, wie OpenLauncherMac.
# Dateiliste per find: neue Swift-Dateien unter Sources/ werden automatisch mitgebaut.
# Aufruf: bash build.sh            → nur bauen (build/Jarvis.app)
#         bash build.sh install    → bauen, nach /Applications/Jarvis.app installieren und starten
#         bash build.sh check      → nur Typprüfung, kein Bundle
set -e
export DEVELOPER_DIR=/Library/Developer/CommandLineTools

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
BUILD_DIR="$PROJECT_DIR/build"
APP_BUNDLE="$BUILD_DIR/Jarvis.app"
SDK="$(xcrun --show-sdk-path)"
# Aus einer Momentaufnahme bauen (APFS-Klon, Millisekunden): Berührt eine parallele Sitzung die Quellen mitten im Bau (git pull --autostash),
# bricht swiftc sonst mit „was modified during the build“ ab.
QUELLEN="$(mktemp -d "${TMPDIR:-/tmp}/jarvis-quellen.XXXXXX")"
trap 'rm -rf "$QUELLEN"' EXIT
cp -Rc "$PROJECT_DIR/Sources" "$QUELLEN/Sources"
SWIFT_FILES=()
while IFS= read -r f; do SWIFT_FILES+=("$f"); done < <(find "$QUELLEN/Sources" -name '*.swift' | sort)
OBJC_FILES=()
while IFS= read -r f; do OBJC_FILES+=("$f"); done < <(find "$QUELLEN/Sources" -name '*.m' | sort)

# sherpa-onnx (C-API) für Parakeet primeline offline – dasselbe Skript wie TVO/CVO, Bibliothek einmal in ~/Library/Caches.
source "$PROJECT_DIR/../voice-overlay-sherpa.sh"
ensure_sherpa || { echo "FEHLER: sherpa-onnx nicht verfügbar"; exit 1; }

PLUGINS="/Applications/Xcode.app/Contents/Developer/Platforms/MacOSX.platform/Developer/usr/lib/swift/host/plugins"
# SwiftUI-Makros (@State, @Entry …) liegen nur in Xcode; die Command Line Tools laden sie von dort (ohne Lizenzprüfung).
FLAGS=(-target arm64-apple-macos26.0 -sdk "$SDK" -swift-version 5 -parse-as-library -plugin-path "$PLUGINS"
       -framework AppKit -framework SwiftUI -framework AVFoundation -framework Speech
       -framework CoreAudio -framework AudioToolbox -framework Carbon -framework UserNotifications
       -framework LocalAuthentication -framework Security -framework CryptoKit -framework PDFKit
       -import-objc-header "$QUELLEN/Sources/ObjC/JarvisObjC.h" -Xcc -I"$(dirname "$SHERPA_HEADER")")

OBJC_FLAGS=(-fobjc-arc -target arm64-apple-macos26.0 -isysroot "$SDK" -I "$(dirname "$SHERPA_HEADER")")

if [ "$1" = "check" ]; then
    for m in "${OBJC_FILES[@]}"; do clang -fsyntax-only "${OBJC_FLAGS[@]}" "$m"; done
    swiftc -typecheck -enable-batch-mode -j 6 "${FLAGS[@]}" "${SWIFT_FILES[@]}"
    echo "=== Typprüfung ok ==="
    exit 0
fi

echo "=== Baue Jarvis ==="
rm -rf "$BUILD_DIR"
mkdir -p "$APP_BUNDLE/Contents/MacOS" "$APP_BUNDLE/Contents/Resources"
BUILD_TIMESTAMP="$(date '+%d.%m.%Y, %H:%M')"
sed "s/__BUILD_TIMESTAMP__/$BUILD_TIMESTAMP/" "$PROJECT_DIR/Info.plist" > "$APP_BUNDLE/Contents/Info.plist"

mkdir -p "$APP_BUNDLE/Contents/Frameworks"
cp "$SHERPA_LIB/libsherpa-onnx-c-api.dylib" "$SHERPA_LIB/libonnxruntime.dylib" "$APP_BUNDLE/Contents/Frameworks/"
OBJC_OBJEKTE=()
for m in "${OBJC_FILES[@]}"; do
    o="$BUILD_DIR/$(basename "$m" .m).o"
    clang -c -O2 "${OBJC_FLAGS[@]}" "$m" -o "$o"
    OBJC_OBJEKTE+=("$o")
done
# -j 6: ohne Angabe übersetzt swiftc eine Datei nach der anderen (~2,5 min statt ~40 s). Hier kein -enable-batch-mode: mit -O fehlen dann die .o-Dateien.
swiftc -o "$APP_BUNDLE/Contents/MacOS/Jarvis" -O -j 6 "${FLAGS[@]}" \
    -L "$SHERPA_LIB" -lsherpa-onnx-c-api -Xlinker -rpath -Xlinker @executable_path/../Frameworks \
    "${OBJC_OBJEKTE[@]}" "${SWIFT_FILES[@]}"

if [ ! -f "$PROJECT_DIR/Resources/AppIcon.icns" ]; then
    bash "$PROJECT_DIR/tools/make-icon.sh" || true
fi
[ -f "$PROJECT_DIR/Resources/AppIcon.icns" ] && cp "$PROJECT_DIR/Resources/AppIcon.icns" "$APP_BUNDLE/Contents/Resources/"
cp "$PROJECT_DIR/funktionen.md" "$PROJECT_DIR/jarvis-wissen.md" "$APP_BUNDLE/Contents/Resources/"
# Vokabular des Modells für das Parakeet-Wörterbuch: nicht Teil des Modell-Downloads, darum im Bundle.
cp "$PROJECT_DIR/../Jarvis/app/src/main/assets/parakeet/bpe.vocab" "$APP_BUNDLE/Contents/Resources/"
# Stand der Handy-Funktionen für die Zeit, in der das Handy nicht erreichbar ist.
cp "$PROJECT_DIR/../Jarvis/app/src/main/assets/funktionen.md" "$APP_BUNDLE/Contents/Resources/handy-funktionen.md" \
    || echo "⚠ Handy-Funktionsdatei fehlt: Ohne Handy zeigt das Gedächtnis dann keine Funktionsübersicht des Handys."

# Signieren zuletzt (nach der finalen Info.plist, sonst verweigert TCC still). Kein --deep: erst die dylibs innen, dann das Bundle.
SIGNING_IDENTITY="Frank Local Dev"
if security find-identity -v -p codesigning | grep -q "$SIGNING_IDENTITY"; then
    for lib in "$APP_BUNDLE/Contents/Frameworks/"*.dylib; do codesign --force --sign "$SIGNING_IDENTITY" "$lib"; done
    codesign --force --sign "$SIGNING_IDENTITY" --entitlements "$PROJECT_DIR/Jarvis.entitlements" "$APP_BUNDLE"
    echo "=== Signiert mit: $SIGNING_IDENTITY ==="
else
    echo "⚠ Zertifikat '$SIGNING_IDENTITY' fehlt – Ad-hoc-Signierung, Berechtigungen nach jedem Build neu erteilen"
    for lib in "$APP_BUNDLE/Contents/Frameworks/"*.dylib; do codesign --force --sign - "$lib"; done
    codesign --force --sign - --entitlements "$PROJECT_DIR/Jarvis.entitlements" "$APP_BUNDLE"
fi
echo "=== Build erfolgreich: $APP_BUNDLE ($BUILD_TIMESTAMP) ==="

if [ "$1" = "install" ]; then
    pkill -x Jarvis 2>/dev/null || true
    sleep 1
    rm -rf /Applications/Jarvis.app
    ditto "$APP_BUNDLE" /Applications/Jarvis.app
    open /Applications/Jarvis.app
    echo "=== Installiert und gestartet: /Applications/Jarvis.app ==="
fi
