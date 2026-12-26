#!/usr/bin/env bash
# Copies the app out of the built disk image and opens a PDF with it.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$PWD/build/check
mkdir -p "$out"
volume=$(hdiutil attach -nobrowse composeApp/build/compose/binaries/main/dmg/*.dmg | grep -o '/Volumes/.*' | head -1)
cp -R "$volume/PDF App.app" /Applications/
hdiutil detach "$volume" >/dev/null
cp core/pdf-engine/src/jvmTest/resources/sample.pdf "$out/First file.pdf"
codesign --verify --deep --strict --verbose=2 '/Applications/PDF App.app' || echo 'No valid signature'
codesign --display --verbose=2 '/Applications/PDF App.app' 2>&1 | grep -E 'Signature|Authority|TeamIdentifier|Timestamp' || true
# What macOS decides about a downloaded copy.
spctl --assess --type execute --verbose=2 '/Applications/PDF App.app' || true
plutil -extract CFBundleDocumentTypes xml1 -o - '/Applications/PDF App.app/Contents/Info.plist' | tee "$out/association.txt"

open -a '/Applications/PDF App.app' "$out/First file.pdf"
library="$HOME/Library/Application Support/PDF App/library.json"
for _ in $(seq 60); do
    # The app lists a file as recent once it has opened it.
    if grep -q 'First file.pdf' "$library" 2>/dev/null; then
        sleep 3
        screencapture -x "$out/first.png" || true
        pgrep -f 'PDF App.app' >/dev/null
        osascript -e 'quit app "PDF App"' || true
        echo 'Installed and opened a file.'
        exit 0
    fi
    sleep 1
done
screencapture -x "$out/failed.png" || true
echo 'The file did not open' >&2
exit 1
