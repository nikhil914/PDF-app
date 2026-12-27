# UI redesign

What was wrong with the first interface, what replaces it, and in which order. The screens were looked at in the screenshots that the tests take, at phone (412 dp), tablet (800 dp) and desktop (1280 dp) widths, and in the code.

## Pillars

1. The document comes first. Tools appear when needed and leave when done.
2. One obvious next step on each screen. Everyday actions have an icon and a label. Rare ones are one level deeper.
3. Plain words. No PDF jargon without a short explanation.
4. Safe to try. Undo is in reach, and what cannot be undone says so first.
5. Friendly, but fit for work documents.

## Audit

The reader, the mark-up tools and signing have an audit of their own with the phases that change them.

| Id | Where | Problem | Fix | Phase |
| --- | --- | --- | --- | --- |
| G1 | Everywhere | The theme sets colours only. No type scale, shapes, spacing or motion | Tokens for all of them in `core/designsystem` | 1 |
| G2 | Everywhere | Text uses whatever font the system has, so the app looks different on every computer | Manrope, bundled. Scripts it lacks fall back to the system | 1 |
| G3 | Everywhere | Filled Material icons beside thin line icons of our own | One line icon set, `AppIcons` | 1 |
| G4 | Everywhere | Dialogs and menus are a pinkish grey that looks disabled | Raised surfaces are white by day and a lighter grey by night | 1 |
| G5 | Everywhere | One accent for everything, so tools are hard to tell apart | A quiet colour for each family: mark up, sign, organize, protect. Always with a label | 1 |
| G6 | Everywhere | Texts are written in the code and cannot be translated | Compose resources. Done for every screen; the questions the app asks when closing, saving and opening, and the menu bar on computers follow | 1 to 7 |
| H1 | Home | A plain text list: no previews, search, sort or favourites | Cards or a list with first pages, search, two orders and favourites | 2 |
| H2 | Home | Only "Open PDF" and "Combine files" show. Signing, pictures to PDF, making smaller and protecting are found only inside a document | Six tools. Each asks for a file and opens straight into the tool | 2 |
| H3 | Home | The empty page is one line of text | An introduction of three panels, a sample to practise on, and an empty state with two buttons | 2 |
| H4 | Home | An X beside every row removes the file at once, and it looks like closing | In the menu of the file, with Undo | 2 |
| H5 | Home | Nothing says which file was read last or how far | "Continue reading" on top, and progress on every file | 2 |
| H6 | Home | "Combine files" opens an empty page with two more buttons | It asks for the files at once, and goes back when none are chosen | 2 |
| P1 | Pages | Text buttons in a row that scrolls sideways. On a phone "Duplicate", "Crop" and "Extract" are off screen | A bar with icons and labels, and "More" for the rest | 5 |
| P2 | Pages | "Make the file smaller" is in a menu called "Document" inside the page organizer | A tool of its own on the start page and in the document | 2, 5 |
| P3 | Pages | The result of making a file smaller is a sentence in a dialog | A success state with the size saved | 5 |
| S1 | Protect | Two password fields and six permissions at once, most of them rarely needed | One password first. Permissions under "Advanced" | 5 |
| S2 | Redact | What is permanent is said only in the last dialog | Steps that say it at the start | 5 |
| S3 | Settings | There is no settings page. The dark theme cannot be chosen, and the name for comments hides in a panel | A page for theme, reading, name, motion, stored previews, licences and privacy | 5 |
| E1 | Errors | Every problem is the same dialog with "OK" | What happened and one thing to do about it: choose another file, try again, save as | 5 |
| E2 | Tabs | The close buttons have a 16 dp cross, and the open tab is hard to see | Clearer tabs, larger targets | 5 |
| I1 | App icon | A flat sheet of paper that looks like a placeholder | A mark of its own | 6 |

### Reader

| Id | Problem | Fix | Phase |
| --- | --- | --- | --- |
| R1 | Five icons without labels at the top of a phone, out of reach of the thumb | A bar at the bottom with icons and labels: Contents, Mark up, Sign, Pages, Display | 3 |
| R2 | Tabs, toolbar and tools take a fifth of a phone screen, always | One bar at the top, one at the bottom. Both leave while reading on and return with a tap or by scrolling back | 3 |
| R3 | Page colour, layout and zoom are one long menu of words, mixed with saving and printing | A Display sheet with small pictures of each choice | 3 |
| R4 | The panel has five text tabs, and two are cut off | Four icons with a title that names the open one. Search has a place of its own | 3 |
| R5 | Searching covers the page with a list | A search bar with the count and arrows. The page stays in view and the list is one tap away | 3 |
| R6 | Selected text offers only "Copy", in the toolbar | A small bar beside the selection: four colours, underline, note and copy | 3 |
| R7 | Long documents have no quick way through | A handle at the edge with the page number and a preview | 3 |
| R8 | Nothing says that there are changes to save | "Not saved" beside the page number | 3 |

### Mark-up and signing

| Id | Problem | Fix | Phase |
| --- | --- | --- | --- |
| M1 | Sixteen tools without labels in a row that scrolls sideways. Most are off screen on a phone | A tray at the bottom with the five used most, and "All tools" in groups with labels | 4 |
| M2 | Colour, width and opacity in a second row that scrolls sideways too | Five colours beside the tools, and one Style panel with a sample line. The colour used last stays in reach | 4 |
| M3 | Leaving means finding the pencil icon again | "Done" at the top, with undo and redo beside it | 4 |
| M4 | "Add signature…" is behind a lock icon | Sign is one of the main tools | 4 |
| M5 | Every choice at once in one dialog, with the saved signatures in a row that scrolls | Saved signatures first, and one tap uses them. Drawing opens at once when there are none | 4 |
| M6 | A signature has to be aimed at a page before it can be seen | It appears in the middle of the page, to be dragged and stretched with a handle for a finger | 4 |
| M7 | Nothing says that signing worked | A note says so and offers to save | 4 |
| M8 | Signing with a certificate stands beside drawing, with no word on what it does | Under "Advanced", with a line that says what it proves | 4 |

## Taps

From a cold start on a phone, with a file that was read before. Choosing in the system's file dialog is not counted.

| Task | Before | Target | Now |
| --- | --- | --- | --- |
| Continue the last file | 1 | 1 | 1 |
| Open another file | 1 | 2 | 1 |
| Combine files | 2 | 2 | 1 |
| Pictures to PDF | 2, under "Combine files" | 2 | 1 |
| Make a file smaller | 5 | 2 | 1 |
| Protect with a password | 3 | 2 | 1 |
| Sign, from the start page | 3 | 2 | 1 |
| Highlight selected text | 2 | 1 | 1 |
| Find a word in an open document | 1 | 1 | 1 |
| Sign an open document again | 5 | 3 | 3 |
| Share or print an open document | 2 | 2 | 2 |

## Phases

1. This document, tokens, theme, font, icons and shared components.
2. Home: previews, tools, search, favourites, introduction, sample, empty states.
3. Reader: bars, Display sheet, contents, search and the bar beside selected text.
4. Mark-up tray and signing.
5. Pages, protect and redact, settings, dialogs, tabs and error states.
6. App icon, illustrations and motion.
7. Accessibility, performance, screenshots and the README.

## Problems and one step

A dialog that reports a problem has a title that says what did not work, one sentence on why, and a button for the step that helps: choose another file, take a missing file off the list, or save under another name. A message without such a step keeps a plain "OK".

The app icon is drawn once in `art/app-icon.svg` and exported for each platform. Android has its own vector layers, one of them in a single colour for themed icons. The illustrations are WebP files in `core/designsystem`, shown by `Illustration` on a round backdrop that follows the theme. Untouched originals of both are in `art`. Tool icons stay vectors in code.

## Previews of files

The start page shows the top of the first page. These pictures are small JPEG files in the app's own folder, one for each recent file, and at most 16 MB of them are held in memory. A file that needs a password never has one: it is deleted as soon as a password is set. It is also deleted when the file leaves the list, and drawn again after saving, so that nothing redacted stays visible.

## Side by side

Two documents, or two places in one, share one set of bars, which act on the side in use. Two sets would take a third of a window and leave the question which one a tool belongs to.

- The side in use has an edge in the accent colour and a bold name. Pressing anywhere in a side makes it the one in use, and what the press lands on works at once: a pen draws its line, a field takes the text. F6 goes to the other side.
- The open panel, the chosen tool and the questions to the AI go along to the other side, so nothing around the pages moves.
- Scrolling together keeps both as far apart as they are when it is switched on, counted in pages. It works between different page sizes, zooms and layouts. To line two versions up, switch it off, move one, and switch it on again.
- Left and right from 600 dp on. Below that top and bottom, with one bar between them that is the divider and has the name of the lower document. The bars of a phone go away while reading on, as with one document.
- Back leaves the view before it leaves the document. Showing another tab keeps the view for later.
- A second place in the same document reads the same open file, so it takes no more memory than its pictures. Both sides together keep to the memory for pictures that one document has.
