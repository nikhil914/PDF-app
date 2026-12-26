# PDF App

An offline PDF reader and annotator for desktop and Android, built with Kotlin Multiplatform and Compose Multiplatform.

## What works

- Several documents open in tabs, with password-protected files supported
- Continuous, single page, two page and horizontal layouts, left to right or right to left
- Zoom from 25% to 800%
- Light, sepia, dark and smart invert modes; smart invert keeps pictures as they are
- Table of contents, page thumbnails and bookmarks
- Search with match case, whole word and regular expressions
- Text selection and copy, links inside the document and to the web
- Highlight, underline, squiggly underline and strike through, each in any colour and opacity, following the lines of text
- Pen with stylus pressure, highlighter, and an eraser for parts or whole strokes; once a stylus is used, hands only scroll
- Lines, arrows, rectangles, ellipses, clouds, text boxes and callouts, which can be moved, resized and restyled
- Notes with author, time and replies, and stamps of your own words with your name and the date
- Comments panel with filter; comments import from XFDF and JSON, and export to those and Markdown
- Undo and redo for every change, and saving that appends to the file and leaves what was there untouched
- Unsaved changes are kept on the device and offered again after a crash
- Recent files with the last page, stored only on the device

## Not there yet

Page editing, forms, signatures, printing, iOS and web. Files are read into memory in full, so 2 GB is the limit on desktop and less on phones.

Limits of the annotation tools:

- Files protected with the old RC4 encryption can be read but not annotated.
- Kinds of annotation the app cannot draw, such as polygons from other programs, are shown but can only be commented on or deleted.
- Stamps hold words, not pictures.
- Android does not tell apps the user's name, so it has to be entered once in the comments panel.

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
| `feature/library`, `feature/reader`, `feature/annotator` | Screens |
| `composeApp` | Tabs and the desktop app |
| `androidApp` | The Android app |

PDF drawing uses [PDFium](https://pdfium.googlesource.com/pdfium/) through [Nucleus](https://github.com/NucleusFramework/Nucleus). Damaged files are rebuilt with [KitePDF](https://github.com/yuroyami/KitePDF).
