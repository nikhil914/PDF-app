# PDF App

An offline PDF reader and editor for desktop and Android, built with Kotlin Multiplatform and Compose Multiplatform. 

## What works

- Several documents open in tabs, with password-protected files supported
- Continuous, single page, two page and horizontal layouts, left to right or right to left
- Zoom from 25% to 800%
- Light, sepia, dark and smart invert modes; smart invert keeps pictures as they are
- Table of contents, page thumbnails and bookmarks
- Search with match case, whole word and regular expressions
- Text selection and copy, links inside the document and to the web
- Forms: text, dates, ticks, choices and lists, checked while typing, with reset and flatten
- Signatures drawn, typed or taken from a photo, kept on the device; digital signing with a certificate file (.p12, .pfx) and checks of existing digital signatures
- Redaction that takes text, drawings and picture pixels out of the file, and lists where the same words are left
- Passwords (AES-256), permissions, document properties and removal of hidden data
- Recent files with the last page, stored only on the device

## Not there yet

Annotations, page editing, printing, iOS and web. Files are read into memory in full, so 2 GB is the limit on desktop and less on phones.

Forms: scripts and calculations are not run. Signing: documents with a password cannot be signed with a certificate, and whether a certificate was revoked is not looked up, because the app works offline. Files with the old RC4 protection open but cannot be changed.

## Build

Needs JDK 21 and, for Android, the Android SDK.

    ./gradlew :composeApp:run               # desktop
    ./gradlew :androidApp:assembleDebug     # Android APK
    ./gradlew jvmTest                       # tests

## Modules

| Module | Holds |
| --- | --- |
| `core/domain` | Geometry, layout, search, selection and undo models |
| `core/pdf-engine` | The engine interfaces, PDFium for drawing and KitePDF for changing files |
| `core/editing` | Edits to an open document: undo, unsaved changes and drafts |
| `core/data` | Recent files and settings |
| `core/designsystem` | Theme |
| `feature/library`, `feature/reader`, `feature/security` | Screens |
| `composeApp` | Tabs and the desktop app |
| `androidApp` | The Android app |

PDF drawing uses [PDFium](https://pdfium.googlesource.com/pdfium/) through [Nucleus](https://github.com/NucleusFramework/Nucleus). Damaged files are rebuilt with [KitePDF](https://github.com/yuroyami/KitePDF).

Typed signatures use [Dancing Script](https://github.com/googlefonts/DancingScript) under the SIL Open Font License; see `feature/security/dancing-script-license.txt`.
