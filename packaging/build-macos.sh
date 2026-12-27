#!/usr/bin/env bash
# Builds the disk image on a Mac, see docs/macos.md. With MAC_IDENTITY it is signed with that certificate
# from the keychain, and with NOTARY_PROFILE also checked by Apple.
set -euo pipefail
cd "$(dirname "$0")/.."

# The app ships with the Java that builds it, and jpackage is missing from the one in Android Studio.
fits() { [ -x "$1/bin/jpackage" ] && grep -qs '^JAVA_VERSION="21\.' "$1/release"; }
if ! fits "${JAVA_HOME:-}"; then
    JAVA_HOME=$(env -u JAVA_HOME /usr/libexec/java_home -v 21 2>/dev/null) || JAVA_HOME=
    fits "$JAVA_HOME" || { echo 'JDK 21 was not found. Install it, or point JAVA_HOME to it.' >&2; exit 1; }
fi
export JAVA_HOME
if [ -n "${NOTARY_PROFILE:-}" ] && [ -z "${MAC_IDENTITY:-}" ]; then
    echo 'Apple only checks signed apps: set MAC_IDENTITY too.' >&2
    exit 1
fi

images=composeApp/build/compose/binaries/main/dmg
rm -f "$images"/*.dmg
if [ -n "${MAC_IDENTITY:-}" ]; then
    ./gradlew :composeApp:packageDmg -Pcompose.desktop.mac.sign=true "-Pcompose.desktop.mac.signing.identity=$MAC_IDENTITY"
else
    ./gradlew :composeApp:packageDmg
fi
image=$(ls "$images"/*.dmg)
if [ -n "${NOTARY_PROFILE:-}" ]; then
    xcrun notarytool submit "$image" --keychain-profile "$NOTARY_PROFILE" --wait
    xcrun stapler staple "$image"
elif [ -n "${MAC_IDENTITY:-}" ]; then
    echo 'Signed, but not checked by Apple, so other Macs still warn.'
else
    echo 'Not signed, so other Macs warn on first start.'
fi
echo "Built $PWD/$image"
