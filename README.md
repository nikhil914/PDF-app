# PDF App

An offline PDF reader and editor for desktop, Android and the web, built with Kotlin Multiplatform and Compose Multiplatform.

## What works

- Several documents open in tabs, with password-protected files supported
- Two documents side by side, or two places in one, each with its own scrolling and zoom, or scrolling together. On a phone they are above each other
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
- Highlight, underline, squiggly underline and strike through, each in any colour and opacity, following the lines of text
- Pen with stylus pressure, highlighter, and an eraser for parts or whole strokes; once a stylus is used, hands only scroll
- Lines, arrows, rectangles, ellipses, clouds, text boxes and callouts, which can be moved, resized and restyled
- Notes with author, time and replies, and stamps of your own words with your name and the date
- Comments panel with filter; comments import from XFDF and JSON, and export to those and Markdown
- Undo and redo for every change, and saving that appends to the file and leaves what was there untouched
- Unsaved changes are kept on the device and offered again after a crash
- Scan paper to PDF: Google's document scanner on Android and photos everywhere, with corners to drag, straightening, and pages to reorder, retake or delete. An unfinished scan is kept until it is saved or thrown away
- Filters for scans that put readable text first. They take away shadows and yellow paper, and make faint print and pencil darker and sharper: automatic, colour, black and white, grey, faint text and photo, each with brightness and contrast. The original photo stays, so any page can be changed again
- Page organizer: drag to reorder, rotate, duplicate, crop, delete, insert blank, lined or grid pages, all with undo
- Merge PDFs and pictures, split by count, range or chapter, extract pages
- Add text, pictures, watermarks, headers, footers, page numbers and Bates numbers, with a preview
- Make files smaller
- A start page with the last file to go on with, recent files with previews, search and favourites, and tools that ask for a file and open straight into the task. All of it stays on the device
- Settings for light, dark or the colours of the device, page colours, your name on comments, stylus, less motion and stored previews
- A sample document to practise on
- Text recognition for scans on desktop and Android, without the internet: it adds invisible text over the picture, so that search, selection, copying, redaction and AI questions work
- Printing on desktop and Android, and sharing on Android
- Reading aloud from the page on screen, from a word or only what is selected, with the words marked and the pages turned along. It goes on behind other tabs and, on Android, with the screen off
- Summaries and answers about the open document from an AI model of your choice, with links to the pages they rest on

## What uses the internet

Documents, photos and scans stay on the device unless you send them somewhere yourself. Two parts of the app use the internet:

- **AI questions**, once you have set them up. They send text of the document to the service you chose; see below.
- **The scanner on Android.** It is part of Google Play services, which download it before its first use. The app takes only the cut out pages from it and cleans them itself, on the phone. Google says that the pictures are worked on only on the phone, and that the scanner sends Google figures about its use: the phone's model, the app's version, an identifier, how long steps took and which errors came up. Phones without Google Play services, or where the scanner cannot be downloaded, take plain photos with their camera app instead, and photos you choose yourself never go through Google's scanner. [docs/google-play.md](docs/google-play.md) lists what to declare for this in Google Play.

## AI questions

They are off until you set them up under "Ask AI". You bring your own key for Claude, OpenAI, Gemini or another service that works like OpenAI's chat completions, and pay that service. It is not in the web and iOS versions yet. On desktop you can also use a model on your own computer, through Ollama or LM Studio, and then nothing leaves it.

- The app asks before it sends the text of a document. If you let it send without asking, the AI settings can take that back. It sends the question and the text of the pages it needs, never the file.
- Keys are encrypted by Windows, or kept in the macOS keychain, the Linux password store (needs `secret-tool`) or the Android keystore. Without such a place the key is forgotten when the app closes.
- Conversations are not stored.
- Long documents are summed up in parts, which takes several requests. For a question, the app picks the pages that share words with it and says how many it read, so an answer can miss something that is worded differently.
- Pages without text, such as scans, have to go through text recognition first.

## Reading aloud

The voices are those of the device, and only voices that work without the internet are offered, so the text stays on the device. Where a system has online voices as well, such as Chrome and Edge, the app leaves them out and says so.

- Columns are read one after the other, and tables row by row. Running headers, page numbers and the hyphens at the ends of lines are not spoken.
- The voice fits the language of the text. Speed and voices are remembered, a voice for each language.
- Pages without text, such as scans, are passed over, and the app says which.

| Platform | Voices |
| --- | --- |
| Android | The speech service of the phone, with controls in the notification and on the lock screen, which show the name of the document. It pauses for calls and when headphones are pulled out |
| Windows | The voices installed in Windows, except the natural ones of the Narrator, which other apps cannot use |
| macOS | The `say` command. It marks sentences, not words |
| Linux | `spd-say` (speech-dispatcher) or `espeak-ng`, where installed. They mark sentences, not words |
| Web | The voices of the browser that are on the device. Chrome on Linux often has none |
| iOS | The voices of iOS. Never tried in the simulator or on a device |

## Platforms

| Platform | State |
| --- | --- |
| Windows, macOS, Linux | Installers that open `.pdf` files. They are not signed, so Windows and macOS warn on first start. Windows also has a [Microsoft Store package](docs/microsoft-store.md), not published yet. The Mac one is [built by hand](docs/macos.md) |
| Android | App with open-with, share, print and scanning with the camera. Password-protected files cannot be printed |
| Web | The same tabs and editing tools as on desktop, without printing, recent files or signing with a certificate. Chrome and Edge can save into the opened file; other browsers download a copy. Pages are drawn by KitePDF, which is slower than PDFium |
| iOS | The same screens as the web, with recent files. The Kotlin code compiles, but editing has never been tried in the simulator or on a device |

## Not there yet

Files are read into memory in full, so 2 GB is the limit on desktop and less on phones and in browsers.

Limits of the web and iOS versions:

- Text boxes and stamps can be Latin, Greek or Cyrillic. Other letters are saved as question marks.
- A browser does all work on one thread, so the page stands still during long edits.
- Scans start from photos. The camera is not built in, though browsers on phones offer it when they ask for a photo.
- For text the app's own font cannot show, such as a file name in Arabic, the web page loads a font from Google.

Limits of text recognition:

- It reads English and 46 other languages in Latin letters, Chinese and Japanese. Hindi, Arabic, Cyrillic, Greek and Korean are not read, and handwriting is unreliable.
- Pages that lie on their side have to be turned first.
- A page takes some seconds, and longer on a phone. You can go on reading and editing meanwhile.
- It is not in the web and iOS versions.
- Adding text to a signed file ends the validity of its signatures; the app asks first.

Limits of the annotation tools:

- Kinds of annotation the app cannot draw, such as polygons from other programs, are shown but can only be commented on or deleted.
- Stamps hold words, not pictures.
- Android does not tell apps the user's name, so it has to be entered once in the comments panel.

Limits of the page tools:

- Text that is already on a page cannot be rewritten.
- Cropping hides the edges of a page and does not remove what they hold.
- Added text can be Latin, Greek or Cyrillic.
- Changing the pages of a signed file ends the validity of its signatures.

Limits of scanning:

- The corners are found by themselves only when light paper lies on something darker. Otherwise they start at the edges of the photo.
- Curved pages of a thick book stay curved.
- Black and white is for text. It turns pictures on the page into dark patches.
- The text of a scan cannot be searched yet.

Limits of forms and security:

- Scripts and calculations in forms are not run.
- Documents with a password cannot be signed with a certificate.
- Whether a certificate was revoked is not looked up, because the app works offline.

Files with the old RC4 protection open but cannot be changed.

## Build

Needs JDK 21 and, for Android, the Android SDK.

    ./gradlew :composeApp:run               # desktop
    ./gradlew :androidApp:assembleDebug     # Android APK, docs/android-release.md has the release build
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
| `core/assist` | Interfaces for text recognition and AI helpers, and the job that makes a document searchable |
| `core/ocr` | Text recognition: finding lines, reading them, reading order |
| `core/ai` | The AI helper: services, keys, choosing pages, page links |
| `core/desktop` | Printing, voices, the single window and ONNX Runtime on desktop |
| `core/speech` | Reading aloud: the order of the text, sentences, languages and playing them |
| `core/data` | Recent files and settings |
| `core/designsystem` | Theme, font, icons and shared components |
| `feature/library`, `feature/reader`, `feature/assistant`, `feature/annotator`, `feature/organizer`, `feature/readaloud`, `feature/scan`, `feature/security` | Screens |
| `composeApp` | Tabs and the app shared by all platforms, and the desktop app |
| `androidApp` | The Android app |
| `webApp`, `iosApp` | The web page and the iOS app |

PDF drawing uses [PDFium](https://pdfium.googlesource.com/pdfium/) through [Nucleus](https://github.com/NucleusFramework/Nucleus). Damaged files are rebuilt with [KitePDF](https://github.com/yuroyami/KitePDF).

Text is recognized with the small [PP-OCRv6](https://github.com/PaddlePaddle/PaddleOCR) models, taken from the [RapidOCR](https://github.com/RapidAI/RapidOCR) package under the Apache License 2.0, and [ONNX Runtime](https://github.com/microsoft/onnxruntime) under the MIT License.

The app is set in [Manrope](https://github.com/googlefonts/manrope) under the SIL Open Font License; see `core/designsystem/manrope-license.txt`.

Typed signatures use [Dancing Script](https://github.com/googlefonts/DancingScript) under the SIL Open Font License; see `feature/security/dancing-script-license.txt`.
