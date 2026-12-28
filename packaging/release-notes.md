Second test release of PDF App, a PDF reader and editor that works offline.

## Download

| For | File |
| --- | --- |
| Windows, most computers | `pdf-app-1.1.0-windows-x64.msi` |
| Windows on ARM | `pdf-app-1.1.0-windows-arm64.msi` |
| Debian, Ubuntu | `pdf-app-1.1.0-linux-x64.deb` |
| Fedora, openSUSE | `pdf-app-1.1.0-linux-x64.rpm` |
| Android 8 or newer | `pdf-app-1.1.0-android-test.apk` |
| Web | `pdf-app-web.zip`, files to put on any web server |

There is no Mac file yet. It is built by hand and can be added here later. Until then, the [first beta](https://github.com/nikhil914/PDF-app/releases/tag/v1.0.0-beta.1) has one without the changes below.

## New since the first beta

- A new look on every screen, with a start page, a new icon and illustrations
- Text recognition for scans on desktop and Android, without the internet
- Scanning paper to PDF, with filters that make faint text readable
- Two documents side by side, scrolling together if you like
- Reading aloud with the voices of the device
- Summaries and answers about a document from an AI model of your choice, with your own key. Off until you set it up
- The web version can edit now

Documents stay on the device unless you send them somewhere yourself. The [README](https://github.com/nikhil914/PDF-app/blob/v1.1.0-beta.1/README.md) says which two features use the internet, and lists the known limits.

## Nothing here is signed yet

- **Windows** shows "Windows protected your PC". Choose More info, then Run anyway. It replaces the first beta.
- **Android**: this is a test build. Allow installing from your browser or file manager. Remove the first beta before installing it, and remove this one before the next. That also removes the recent files, saved signatures and unsaved changes in the app, so save your work first.

`SHA256SUMS.txt` lets you check that a download is complete.

## What has and has not been tried

- The Windows and Debian installers were installed on build machines, where the app opened PDFs. The automated tests passed on Linux. On Windows one of them failed: in the black and white filter for scans, very small print came out a little heavier than allowed.
- The Fedora package was built but not installed.
- The Android app was tried on virtual phones only, not on a real one.
- The web version opened PDFs in Chrome only.
- Printing has not been tried with a real printer.

Keep a copy of important files before editing them.
