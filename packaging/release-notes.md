First test release of PDF App, a PDF reader and editor that works offline.

## Download

| For | File |
| --- | --- |
| Windows, most computers | `pdf-app-1.0.0-windows-x64.msi` |
| Windows on ARM | `pdf-app-1.0.0-windows-arm64.msi` |
| Mac with Apple silicon | `pdf-app-1.0.0-macos-arm64.dmg` |
| Mac with Intel | `pdf-app-1.0.0-macos-x64.dmg` |
| Debian, Ubuntu | `pdf-app-1.0.0-linux-x64.deb` |
| Fedora, openSUSE | `pdf-app-1.0.0-linux-x64.rpm` |
| Android 8 or newer | `pdf-app-0.1.0-android-test.apk` |
| Web | `pdf-app-web.zip`, files to put on any web server |

## Nothing here is signed yet

- **Windows** shows "Windows protected your PC". Choose More info, then Run anyway.
- **macOS** refuses the first start. Open System Settings, Privacy & Security, and choose Open Anyway.
- **Android**: this is a test build. Allow installing from your browser or file manager. A later version will not install over it, so you will have to remove this one first, which also removes its recent files, saved signatures and unsaved changes.

`SHA256SUMS.txt` lets you check that a download is complete.

## What is in it

Reading with tabs, search and dark modes. Highlights, drawing, notes and stamps. Forms, signatures, passwords and redaction. Reordering, merging and splitting pages. Printing on desktop and Android.

**The web version only reads.** There is no iPhone app in this release.

## What has and has not been tried

- The Windows, Mac and Debian installers were installed on build machines, where the app opened PDFs and passed its automated tests. No person has used them yet.
- The Fedora package was built but not installed.
- The Android app was built but has not run on a phone or tablet.
- The web version opened PDFs in Chrome only.
- Printing has not been tried with a real printer.

Keep a copy of important files before editing them.

The [README](https://github.com/nikhil914/PDF-app/blob/v1.0.0-beta.1/README.md) lists all features and known limits.
