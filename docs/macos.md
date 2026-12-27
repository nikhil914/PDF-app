# Building the Mac app

The `.dmg` is built by hand on a Mac. The Installers workflow covers Windows and Linux.

## Once

1. Install Apple's command line tools: `xcode-select --install`
2. Install JDK 21, for example Temurin from https://adoptium.net. Take the build for the chip of the Mac: aarch64 for Apple silicon, x64 for Intel. The Java inside Android Studio is not enough, because it has no `jpackage`.
3. Get the code: `git clone https://github.com/nikhil914/PDF-app.git`

## Every time

In the `PDF-app` folder:

    git pull
    packaging/build-macos.sh
    packaging/check-macos.sh

The first command that builds takes longest, because it downloads what it needs. macOS may ask whether Terminal may control Finder. That is for arranging the window of the disk image.

The file lands in `composeApp/build/compose/binaries/main/dmg/`, and the script prints its full path. `check-macos.sh` starts the app from it and opens a PDF. It uses a temporary copy with its own data, so an installed PDF App is left alone, but it has to be closed.

The `.dmg` only works on the kind of Mac it was built on: one from an Apple silicon Mac does not run on Intel Macs. Add the file to a release by hand.

## Signing

Without signing the app works, but macOS warns when it was downloaded. To get rid of the warning you need:

- A paid Apple Developer Program membership.
- A "Developer ID Application" certificate with its key in the keychain. Xcode makes one under Settings, Accounts, Manage Certificates. `security find-identity -v -p codesigning` shows its full name.
- An app-specific password from account.apple.com, stored in the keychain once with `xcrun notarytool store-credentials pdf-app`, which asks for it together with the Apple ID and the team ID.

Then build with the full name of the certificate:

    MAC_IDENTITY="Developer ID Application: Name (TEAMID)" NOTARY_PROFILE=pdf-app packaging/build-macos.sh

macOS asks whether `codesign` may use the key. Nothing of this belongs in the repository.
