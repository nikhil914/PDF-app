#!/usr/bin/env bash
# Builds the disk image. With MAC_CERTIFICATE it is signed, and with APPLE_ID also notarized by Apple.
set -euo pipefail
cd "$(dirname "$0")/.."
options=()
if [ -n "${MAC_CERTIFICATE:-}" ]; then
    folder=$(mktemp -d)
    keychain=$folder/signing.keychain-db
    trap 'security delete-keychain "$keychain"; rm -r "$folder"' EXIT
    password=$(uuidgen)
    base64 -D <<<"$MAC_CERTIFICATE" >"$folder/certificate.p12"
    security create-keychain -p "$password" "$keychain"
    security set-keychain-settings -lut 21600 "$keychain"
    security unlock-keychain -p "$password" "$keychain"
    security import "$folder/certificate.p12" -k "$keychain" -P "${MAC_CERTIFICATE_PASSWORD:-}" -T /usr/bin/codesign
    security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$password" "$keychain" >/dev/null
    # codesign finds keys only in keychains on the search list.
    security list-keychains -d user -s "$keychain" $(security list-keychains -d user | tr -d '"')
    identity=$(security find-certificate -a -c 'Developer ID Application: ' "$keychain" | sed -n 's/.*"alis"<blob>="\(.*\)"$/\1/p' | head -1)
    [ -n "$identity" ] || { echo 'MAC_CERTIFICATE holds no "Developer ID Application" certificate' >&2; exit 1; }
    options+=(-Pcompose.desktop.mac.sign=true "-Pcompose.desktop.mac.signing.identity=$identity" "-Pcompose.desktop.mac.signing.keychain=$keychain")
fi
./gradlew :composeApp:packageDmg ${options[@]+"${options[@]}"}
if [ -z "${MAC_CERTIFICATE:-}" ]; then
    echo 'Not signed: no certificate was given.'
elif [ -z "${APPLE_ID:-}" ]; then
    echo 'Signed, but not notarized: no Apple ID was given, so macOS still warns.'
else
    ./gradlew :composeApp:notarizeDmg "${options[@]}" "-Pcompose.desktop.mac.notarization.appleID=$APPLE_ID" \
        "-Pcompose.desktop.mac.notarization.password=$APPLE_APP_PASSWORD" "-Pcompose.desktop.mac.notarization.teamID=$APPLE_TEAM_ID"
    xcrun stapler validate composeApp/build/compose/binaries/main/dmg/*.dmg
fi
