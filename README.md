# PDF App

An offline PDF reader for desktop and Android, built with Kotlin Multiplatform and Compose Multiplatform. Editing is planned; this version only reads.

## What works

- Several documents open in tabs, with password-protected files supported
- Continuous, single page, two page and horizontal layouts, left to right or right to left
- Zoom from 25% to 800%
- Light, sepia, dark and smart invert modes; smart invert keeps pictures as they are
- Table of contents, page thumbnails and bookmarks
- Search with match case, whole word and regular expressions
- Text selection and copy, links inside the document and to the web
- Recent files with the last page, stored only on the device
- Printing on desktop and Android, and sharing on Android

## Platforms

| Platform | State |
| --- | --- |
| Windows, macOS, Linux | Installers that open `.pdf` files. They are not signed, so Windows and macOS warn on first start |
| Android | App with open-with, share and print. Password-protected files cannot be printed |
| Web | Reads one document at a time, without editing, printing or recent files. Pages are drawn by KitePDF, which is slower than PDFium |
| iOS | The same reader as the web. The Kotlin code compiles, but the app has never been built in Xcode or run on a device |

## Not there yet

Annotations, page editing, forms and signatures. Files are read into memory in full, so 2 GB is the limit on desktop and less on phones.

## Build

Needs JDK 21 and, for Android, the Android SDK.

    ./gradlew :composeApp:run               # desktop
    ./gradlew :androidApp:assembleDebug     # Android APK
    ./gradlew :composeApp:packageDistributionForCurrentOS   # installers for this computer
    ./gradlew :webApp:wasmJsBrowserDistribution             # web page, in webApp/build/dist
    ./gradlew jvmTest                       # tests

For iOS, open `iosApp/xcode/PDFApp.xcodeproj` in Xcode 16 or newer.

## Modules

| Module | Holds |
| --- | --- |
| `core/domain` | Geometry, layout, search, selection and undo models |
| `core/pdf-engine` | The engine interfaces, PDFium for drawing and KitePDF for changing files |
| `core/editing` | Edits to an open document: undo, unsaved changes and drafts |
| `core/assist` | Interfaces for text recognition and AI helpers. No provider is included |
| `core/desktop` | Printing and the single window on desktop |
| `core/data` | Recent files and settings |
| `core/designsystem` | Theme |
| `feature/library`, `feature/reader` | Screens |
| `feature/viewer` | The read-only app shared by the web and iOS |
| `composeApp` | Tabs and the desktop app |
| `androidApp` | The Android app |
| `webApp`, `iosApp` | The web page and the iOS app |

PDF drawing uses [PDFium](https://pdfium.googlesource.com/pdfium/) through [Nucleus](https://github.com/NucleusFramework/Nucleus). Damaged files are rebuilt with [KitePDF](https://github.com/yuroyami/KitePDF).
