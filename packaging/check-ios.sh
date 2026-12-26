#!/usr/bin/env bash
# Builds the iPhone app and opens a PDF with it in the simulator.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$PWD/build/check
mkdir -p "$out"
xcodebuild -version
xcodebuild -project iosApp/xcode/PDFApp.xcodeproj -scheme PDFApp -configuration Debug -sdk iphonesimulator \
    -destination 'generic/platform=iOS Simulator' -derivedDataPath build/ios CODE_SIGNING_ALLOWED=NO build >"$out/xcodebuild.log" 2>&1 ||
    { grep -E 'error|e: |FAILED|warning: unre|What went' -A3 "$out/xcodebuild.log" | head -80; tail -30 "$out/xcodebuild.log"; exit 1; }
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
found = [d for r, ds in sorted(json.load(sys.stdin)["devices"].items()) if "iOS" in r for d in ds if d["name"].startswith("iPhone")]
print(found[-1]["udid"])')
xcrun simctl boot "$phone"
xcrun simctl bootstatus "$phone" >/dev/null
id=io.github.nikhil914.pdfapp
xcrun simctl install "$phone" build/ios/Build/Products/Debug-iphonesimulator/PDFApp.app
shot() { sleep "$2"; xcrun simctl io "$phone" screenshot "$out/$1.png" >/dev/null 2>&1; sips -Z 1000 "$out/$1.png" >/dev/null; }
xcrun simctl launch "$phone" "$id"
shot ios-start 15
data=$(xcrun simctl get_app_container "$phone" "$id" data)
cp core/pdf-engine/src/jvmTest/resources/sample.pdf "$data/Documents/"
xcrun simctl terminate "$phone" "$id"
SIMCTL_CHILD_CHECK_FILE="$data/Documents/sample.pdf" xcrun simctl launch "$phone" "$id"
shot ios-read 15
xcrun simctl terminate "$phone" "$id"
xcrun simctl uninstall "$phone" com.apple.Preview || echo 'Preview stays'
xcrun simctl openurl "$phone" "file://$data/Documents/sample.pdf" || echo 'openurl failed'
shot ios-handed-over 15
xcrun simctl spawn "$phone" launchctl list | grep "$id" || echo 'The app is not running'
