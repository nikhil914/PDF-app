#!/usr/bin/env bash
# Opens a PDF with the app from the built disk image. It runs a copy in a temporary folder with its own
# data, so an installed PDF App and its files stay as they are.
set -euo pipefail
cd "$(dirname "$0")/.."
if pgrep -x 'PDF App' >/dev/null; then
    echo 'Close PDF App first.' >&2
    exit 1
fi
# Short, because sockets do not work in deep folders.
work=$(mktemp -d /tmp/pdf-app-check.XXXXXX)
app="$work/PDF App.app"
program="$app/Contents/MacOS/PDF App"
finish() {
    pkill -f "$program" || true
    for _ in 1 2 3 4 5; do pgrep -f "$program" >/dev/null || break; sleep 1; done
    [ ! -d "$work/image" ] || hdiutil detach "$work/image" -force >/dev/null || true
    # Otherwise Finder keeps offering the copy for PDFs.
    /System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -u "$app" || true
    rm -rf "$work"
}
trap finish EXIT

mkdir "$work/home" "$work/image"
hdiutil attach -readonly -nobrowse -mountpoint "$work/image" composeApp/build/compose/binaries/main/dmg/*.dmg >/dev/null
cp -R "$work/image/PDF App.app" "$app"
hdiutil detach "$work/image" >/dev/null
rmdir "$work/image"
cp core/pdf-engine/src/jvmTest/resources/sample.pdf "$work/First file.pdf"

codesign --verify --deep --strict --verbose=2 "$app" || echo 'No valid signature'
codesign --display --verbose=2 "$app" 2>&1 | grep -E 'Signature|Authority|TeamIdentifier|Timestamp' || true
# What macOS decides about a downloaded copy.
spctl --assess --type execute --verbose=2 "$app" || true
plutil -extract CFBundleDocumentTypes xml1 -o - "$app/Contents/Info.plist" | grep -i pdf

data="$work/home/Library/Application Support/PDF App"
# Finder hands over a double-clicked file the same way.
open -n -a "$app" --env "JAVA_TOOL_OPTIONS=-Duser.home=$work/home" --stderr "$work/log.txt" "$work/First file.pdf"
for _ in $(seq 60); do
    # The app lists a file as recent once it has opened it.
    if grep -q 'First file.pdf' "$data/library.json" 2>/dev/null && pgrep -f "$program" >/dev/null; then
        echo 'The app started and opened a file.'
        exit 0
    fi
    sleep 1
done
echo 'The file did not open' >&2
cat "$work/log.txt" >&2 || true
exit 1
