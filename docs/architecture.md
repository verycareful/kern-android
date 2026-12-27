# Architecture - Kern

## Overview

Kern is a single-Activity Android app built with Kotlin and Jetpack Compose. It registers intent filters for supported MIME types, so any file manager or app on the device can hand a file directly to Kern via "Open with". Kern reads and writes files in place - no copying to an internal folder, no cloud sync, no data leaving the device.

## Key components

| Component | Location | Responsibility |
|-----------|----------|----------------|
| File browser | `src/browser/` | Scans Documents + Downloads, renders the file list |
| Intent receiver | `src/browser/IntentHandler.kt` | Receives "Open with" intents, routes to the correct editor |
| CSV editor | `src/editors/csv/` | OpenCSV-backed table editor |
| Excel editor | `src/editors/excel/` | Apache POI xlsx |
| Word editor | `src/editors/word/` | Apache POI docx |
| PowerPoint editor | `src/editors/pptx/` | slides drawn and edited by kernkraft: text, objects, tables, pictures, charts, SmartArt, equations, ink, comments, slides, notes, masters and themes |
| PDF editor | `src/editors/pdf/` | Compose PDF viewer and editor: pages, annotations, text |
| EPUB reader | `src/editors/epub/` | reading and editing on kernkraft's EPUB engine (`src/epub-bridge/`) |
| Text and Markdown editor | `src/editors/text/` | Raw source editor for Markdown, plain text and code; Markdown toolbar, colours, line numbers and syntax errors |
| Markdown preview | `src/editors/markdown/` | the offline WebView preview of kernkraft's page |
| PDF bridge | `src/pdf-bridge/` | JNI bridge to the kernkraft PDF engine |
| Markdown bridge | `src/markdown-bridge/` | JNI bridge to kernkraft's Markdown, code colours and syntax checks |
| Slides bridge | `src/slides-bridge/` | JNI bridge to kernkraft's slides engine |
| Languages | `src/i18n/` | Language registry, the app language, `UiText`, capitals and relative times |
| Settings | `src/settings/` | Settings screen, language screen and its first-launch question, open source notices |
| Shared | `src/shared/` | Compose theme, common components, file utilities |

## Navigation

Single Activity. Compose `NavHost` with these destinations:

```
FileBrowser (home)
  -> CsvEditor(filePath)
  -> ExcelEditor(filePath)
  -> WordEditor(filePath)
  -> PdfEditor(filePath)
  -> PptEditor(filePath)
  -> EpubEditor(filePath)
  -> TextEditor(filePath) for Markdown and plain text
```

External "Open with" intents bypass FileBrowser and land directly on the correct editor.

## File access model

- Primary: `MANAGE_EXTERNAL_STORAGE` (scoped guidance toward Documents + Downloads)
- Secondary: SAF (Storage Access Framework) for files opened via picker or "Open with"
- Intent filters registered for supported MIME types
- No app-owned folder. Files are read and written at their original path.

## PDF bridge

Every PDF feature goes through kernkraft, a Rust PDF library, over the JNI bridge in `src/pdf-bridge/`. `KernkraftSession` is a handle-based surface: open, render a page, read its text, links, blocks, fonts and annotations, apply an edit, undo and redo, append the edits to the file, and write a compacted copy. Each call is one JSON request and one JSON answer.

An open PDF is a `PdfEditSession` (`src/editors/pdf/PdfEditSession.kt`): a private copy of the document in the cache that the engine reads, and the working file the page view draws from, which is made at the first edit. Until then the page view draws from the private copy. Saving appends an incremental update to the user's file, so its original bytes are never rewritten. A session's folder is deleted when it closes; folders that no open session holds, left by a process that ended, are deleted when the next session starts (`SessionFolders`).

Android's own PDF renderer supplies the page count at open and page widths, and draws the pages of a file kernkraft cannot open.

## Markdown preview

The editor always works on the raw Markdown. Preview renders it in two steps:

1. `KernkraftMarkdown` (`src/markdown-bridge/`) renders the text through kernkraft's native library: CommonMark plus the GitHub extensions (tables, task lists, strikethrough, autolinks, footnotes, alerts, heading anchors, YAML front matter), `$...$` / `$$...$$` maths, `math` and `mermaid` fences, and `:shortcode:` emoji. Images next to the file, in Markdown or in an HTML `img` tag, are inlined as `data:` URIs, and missing images, broken links and bad front matter come back as problems.
2. `MarkdownPreview` loads kernkraft's `preview.html` once from `assets/preview/` (with KaTeX, Mermaid, highlight.js, `preview.js` and `preview.css`, copied from kernkraft at build time) in a WebView with no file or content access, and hands it each body through `window.kernPreview`. The page's own maths and diagram errors come back as problems too, and all of them are listed above the preview.

The page's content security policy runs only the bundled scripts: script tags, event handlers and `javascript:` links written in a document are refused, and images other than `data:` URIs are not loaded, so the preview never reaches the network. Web, mail and phone links open in the app the system picks.

Text files are saved in the encoding, byte order mark and line endings they were opened with, so an unedited file is written back byte for byte.

## Moving through a document

Every viewer that scrolls vertically wraps its scroller in `FastScrollBox` (`src/shared/ui/FastScrollbar.kt`). A vertical swipe that starts in a narrow strip along the right edge shows a scroll bar whose thumb follows the finger from where it already is; the bar fades out 1.5 s after the finger lifts. The gesture is watched before the document sees it and is taken only once it is clearly a vertical drag, so taps, long presses, sideways swipes and pinch zoom near the edge still reach the document.

Each scroller is adapted to `FastScrollTarget`, which sees it as a fraction of its scrollable range: `ScrollState` (text editor), `LazyListState` (PDF pages, Word blocks, EPUB blocks; the list's length is estimated from the items on screen), the preview WebView (whose own indicator is hidden while the bar shows), and the spreadsheet grid's row offset. The geometry is in `FastScrollMath`, free of Compose.

Files with pages take a number in `GoToPageDialog` (`src/shared/ui/GoToPageDialog.kt`): tapping the page counter in PDF, the slide counter in PowerPoint or the chapter counter in EPUB opens it. A number outside the document is refused, never clamped.

## The place in a file

A file opens where the reader left it: the page of a PDF, the chapter and block of an EPUB, the block of a Word document, the slide of a presentation, the sheet and top left cell of a spreadsheet, the top line and caret of a text file, and for Markdown also whether it was in Edit or Preview. Each editor's ViewModel has a `PlaceKeeper` (`src/shared/place/PlaceKeeper.kt`), which reads the place as the document loads; the screen goes there once it is laid out and notes each move. The place is kept half a second after the last move and when the editor closes. A document that is now shorter opens at its end.

`PlaceStore` holds the places of the 200 files used last in one small file in the app's private storage, outside Android's backup. A file on the device's storage goes by its path, whether it was opened from Kern's list or the system's picker; one from another app goes by the address that app gave. Deleting a file in Kern drops its place.

## Find and replace

Every editor has a magnifier in its top bar, left of Save, that opens the find bar (`src/shared/ui/FindBar.kt`) under the top bar. The bar edits a `FindState` (`src/shared/find/FindState.kt`): the find and replace fields, the match case toggle (on by default) and the regex toggle (off by default), and which match is current. Each editor's ViewModel implements `FindTarget`, searching its own content and doing its own replacing; the bar never sees a document. Editors scroll to a match when `FindState.revision` changes, which happens when the user moves between matches or replaces, not while they type.

The engine (`TextFinder`) is plain Kotlin over `java.util.regex`. With regex off, the find text and the replacement are both literal; with regex on, `^` and `$` match at line boundaries and the replacement takes `$1` and `${name}` group references. Matches that are empty are skipped. A document is searched as segments (a paragraph, a cell, a text box, a chapter block), so a match never runs across two of them. `FindSearch` (`src/shared/find/FindSearch.kt`) reads the segments in a snapshot and searches them off the main thread: a new query waits for typing to pause, a newer change cancels the search still running, and at most 10,000 matches are kept. Replace all searches the whole text itself. In Word and PowerPoint, replacing inside styled text keeps the style of the first character replaced (in Word through `AnnotatedReplace.kt`, in PowerPoint by the engine). PowerPoint searches each paragraph of every slide, table cells and grouped shapes included. Replace all is one undo step where the editor has undo, and changes nothing if any replacement fails. An Excel formula cell is found but never replaced, since writing its text back would turn the formula into plain text.

The Markdown preview and PDF can only find. The preview uses the WebView's own search; PDF uses `PdfTextLayer` (`src/editors/pdf/PdfTextLayer.kt`), read through the kernkraft engine session that opens with the document, so it works on every supported Android version and also serves text selection and links. Both search literally and ignore case, so the toggles are greyed out there.

## Languages and text direction

Interface text comes from string resources, one folder per language, listed in `Languages` (`src/i18n/Languages.kt`). `AppLocale` keeps the language the app is shown in, which may differ from the phone's: on Android 13 and later in the system's per app language setting, below that in private preferences, and `MainActivity` applies it to every screen when it starts. View models name their messages as `UiText`, resolved in the language on screen when drawn.

Kern's screens follow the direction of the app's language. Documents are laid out in their own geometry (`DocumentGeometry`, `src/shared/ui/DocumentGeometry.kt`), and each paragraph, cell or table takes the direction saved in the file. See [localization.md](localization.md) for the folders, the checks and how to add a language.

## Open source notices

Settings > Notices shows the licence of everything in the app. A build task (`generate<Variant>Notices` in `build.gradle.kts`) writes them into the assets: for each runtime library, the licence and notice files from its jar and the licence its POM names, with `licenses/libraries/` and `licenses/common/` filling in where a jar has none; and for bundled fonts and preview assets, the entries in `licenses/index.tsv`.

## Books

An open EPUB is a working copy that kernkraft's EPUB engine reads and writes, held the same way as a presentation's. The engine owns the book's text, its undo history and its saving; the screen draws the blocks it is given (headings, paragraphs, lists, quotations, tables, pictures) and sends each change back. A signed book asks before a save removes its signature.

## Presentations

An open presentation is a copy in the cache that kernkraft's slides engine reads and writes (`src/shared/io/WorkingCopy.kt`). The screen draws each object as a picture of its own, and every change (typing, objects, tables, slides, notes) goes to the engine, which keeps the undo history. A save is written back only if the document is still what was read, so another app's change is never overwritten.

Unsaved changes are also written to a recovery copy (`SlideRecovery.kt`, in storage that is not backed up) two seconds after they are made and when the app is stopped. The next opening offers to restore them.

## Data flow

1. User taps a file in the browser, or shares a file to Kern via "Open with".
2. `IntentHandler` resolves the MIME type, picks the editor, and passes the URI.
3. The editor opens the file (via SAF URI or direct path) and loads it into memory.
4. Compose renders the editable state.
5. On save, the editor writes back to the original URI/path.

## Dependencies

| Library | Purpose | License |
|---------|---------|---------|
| Apache POI | xlsx, docx | Apache 2.0 |
| OpenCSV | CSV parsing | Apache 2.0 |
| KaTeX (bundled asset) | Maths in the Markdown preview | MIT |
| Mermaid (bundled asset, built by `scripts/mermaid/build.mjs`) | Diagrams in the Markdown preview | MIT |
| elkjs (inside the Mermaid bundle) | ELK diagram layout | GPL-3.0-or-later (offered with EPL-2.0) |
| highlight.js (bundled asset) | Code colouring in the Markdown preview | BSD-3-Clause |
| Jetpack Compose | UI | Apache 2.0 |
| Kotlin Coroutines | Async file ops | Apache 2.0 |
