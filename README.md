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
- Page organizer: drag to reorder, rotate, duplicate, crop, delete, insert blank, lined or grid pages, all with undo
- Merge PDFs and pictures, split by count, range or chapter, extract pages
- Add text, pictures, watermarks, headers, footers, page numbers and Bates numbers, with a preview
- Make files smaller
- Recent files with the last page, stored only on the device

## Not there yet

Annotations, forms, signatures, printing, iOS and web. Text that is already on a page cannot be rewritten.

Cropping hides the edges of a page and does not remove what they hold. Added text can be Latin, Greek or Cyrillic. Changing a signed file ends the validity of its signatures, and files protected with RC4 can only be read.

Files are read into memory in full, so 2 GB is the limit on desktop and less on phones.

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
| `feature/library`, `feature/reader`, `feature/organizer` | Screens |
| `composeApp` | Tabs and the desktop app |
| `androidApp` | The Android app |

PDF drawing uses [PDFium](https://pdfium.googlesource.com/pdfium/) through [Nucleus](https://github.com/NucleusFramework/Nucleus). Damaged files are rebuilt with [KitePDF](https://github.com/yuroyami/KitePDF).
