# Changelog - Kern Android

All notable changes documented here. Format: [Keep a Changelog](https://keepachangelog.com/), with one deviation: dated release entries are timestamped to the minute with timezone (`YYYY-MM-DD HH:MM (TZ)`).

## [0.3.0.0] - 2026-12-22 21:43 IST

Kern opens source code, reopens files where they were left, and shares its Markdown engine with Kern Desktop.

### Added
- **Code Files**: about 70 kinds of source and config file (Kotlin, Rust, Python, C++, JSON, YAML and more) open in the text editor, from Kern's file list and through "Open with". They are coloured by language, in tones for light and dark. Files over 200,000 characters stay uncoloured
- **Syntax Errors**: errors in JSON, TOML, YAML and XML, and in about 20 programming languages, are marked in the text and listed above it. Tapping one goes to it. When a file could not be checked to its end, the list says so
- **Markdown Problems**: a list above the preview names missing images, links to files or headings that do not exist, invalid front matter, and maths or diagrams that could not be drawn. Tapping one opens the editor at its line
- **Files Open Where They Were Left**: the page of a PDF, the chapter of an EPUB, the slide, the sheet and cell, or the place in a text, for the 200 files used last. The places stay on the phone, outside Android's backup. Zoom is not kept, and a renamed or moved file starts from the beginning
- **Text Size**: a setting from 50% to 300% for Markdown and plain text, in the editor and the preview (closes #68)
- **Line Numbers** in the text and Markdown editor
- **Pull to Refresh** in the file list
- **Lite APK**: each release also has `kern-<version>-lite.apk`, a smaller download. It opens code files in about 20 common languages without colours or error marks; everything else is the same. Either APK installs over the other and keeps the settings (closes #69)

### Changed
- **Markdown Preview**: drawn by kernkraft, the engine Kern Desktop uses, in place of commonmark-java. The editor's Markdown colours come from the same engine, so they agree with the preview
- **Text Editor**: only the paragraph being edited is laid out again after a keystroke, not the whole file. Undo goes back a word at a time, a flick keeps the text moving, and pasted text comes in without formatting
- **Save Compacted Copy**: shows the size of the original and of the copy before asking where to save, and says when the copy is no smaller (closes #66). Compacting also saves more: over 100 test PDFs, 22.5% in total where it was 0.1%. A compacted copy is at least PDF 1.5, and a PDF/A-1 file is no longer PDF/A-1 once compacted
- **Landscape**: the file list, PDF, CSV, Excel and PowerPoint use the full width beside the camera. Word, EPUB, Markdown and plain text keep clear of it by the same margin on both sides (closes #67)
- **Comorian**: listed as `Comorian (in Swahili)`, because its text was Swahili in all but a few strings. That makes 130 languages
- **Text a PDF Render Leaves Out**: the notice gives the font's own name, such as `ZapfDingbats`, not the page's key for it, such as `F1`
- **PDF Engine**: kernkraft 0.3.0.0 (from 0.2.7.0)
- **Download Size**: the full APK is larger, mostly from the code grammars, which the lite APK leaves out

### Fixed
- **File List**: files added, changed or deleted by another app show when Kern comes back to the screen, and when a file is closed. They were missed until Kern was restarted (closes #65)
- **Kern Closing with the Preview**: when Android ends the process that draws the Markdown preview, Kern loads the preview again. Kern used to close, and unsaved text was lost (closes #71)
- **Switching to Preview**: the preview stays loaded while the text is edited. It was built again at every switch and started at the top (closes #72)
- **Phones Set to Tosk Albanian**: Kern shows its Albanian text. It showed English
- **Licence Notices**: the licence texts of the `jni` crate, which its published package leaves out, are in the notices (closes #70)

### Security
- The build accepts only the three phone architectures Kern is built for, and no longer runs that list as part of a script (closes #74)

### Tests
- `MarkdownPreviewIsolationTest.kt`: scripts, event handlers and frames in a document do nothing in Kern's own preview, and it reads no files or web addresses (closes #73)
- `MarkdownPreviewInstrumentedTest.kt`, `MarkdownPageTest.kt`, `MarkdownProblemsTest.kt`: the preview page, its content policy and the list of problems
- `KernkraftMarkdownTest.kt`, `KernkraftMarkdownInstrumentedTest.kt`: the bridge to kernkraft's Markdown, code colours and syntax checks
- `SourceTextBoxTest.kt`, `EditHistoryTest.kt`, `CodeDocumentTest.kt`, `SyntaxProblemsTest.kt`, `SaveAsTypeTest.kt`, `CodeColoursInstrumentedTest.kt`: the text editor, its undo history, code files, and the names Save as gives them
- `PlaceStoreTest.kt`, `EditorPlaceTest.kt`, `EditorPlaceInstrumentedTest.kt`: every editor opens where it was left
- `FileBrowserViewModelTest.kt`: scans on return and after closing a file, one at a time
- `CutoutInsetsTest.kt`: margins beside the camera
- `AppLocaleTest.kt`: a phone set to a language that is shown in the text of another

### Results
- 1099 tests across 95 suites, all passed (38s, local Gradle `testDebugUnitTest`); lint: no errors; debug build passes
- 297 instrumented tests across 52 classes, all passed (160s, split over two Android 16 (API 36) x86_64 emulators)
- Release script tests: 18 passed
- CI on pull request #75: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.13] - 2026-12-17 19:36 IST

Releases are signed with one key, so Kern can be updated in place.

**Uninstall Kern once before installing this version.** It is signed with a new key, and Android will not install it over an earlier copy. Your documents are not touched: Kern edits them where they are. Its settings, pinned files and recent files are reset.

### Fixed
- **Updating Kern**: later releases install over this one. Each earlier release was signed with a debug key of its own, so Android refused to install one over another

### Changed
- **Release APK**: the download is `kern-<version>.apk`, a release build that is minified and not debuggable. It was a debug build

### Security
- A release is published only when its APK is signed with the release key, certificate SHA-256 `F7:D3:1A:46:35:7D:C8:F8:FB:27:E8:DE:DC:FA:71:02:F5:C3:5E:AC:BF:83:79:A7:AD:FF:F8:EB:86:CE:40:30`

### Results
- 1025 tests across 88 suites, all passed (local Gradle `testDebugUnitTest`); lint: no errors; debug and release builds pass
- 276 instrumented tests, all passed (265s, Android 16 (API 36) x86_64 emulator)
- Release script tests: 18 passed
- A minified, signed build opened, edited and saved DOCX, XLSX, PPTX, PDF, CSV, EPUB and Markdown files (Android 17 phone, arm64)

## [0.2.1.12] - 2026-12-17 14:05 IST

Large and sparse spreadsheets open without stalls.

### Fixed
- **Opening Large Spreadsheets**: an Excel sheet with a value or formatting far down or far to the right opens without stalling or running out of memory. Only the cells that hold something are kept, and blank formatted rows still show and can be filled in
- **Opening Large CSV Files**: a CSV file is read one record at a time, and nothing is prepared for each row in the way of the screen
- **Find in Sparse Sheets**: find passes over the blank cells at the end of a row

### Tests
- `SheetCellsTest.kt`: edits, inserted rows and columns over the cells as read, a saved view that later edits do not change, and find in a sheet formatted to its last row and column
- `ExcelDocumentTest.kt`: blank formatted rows and cells, a value in the last row, and a merge past the last value
- `CsvEditorViewModelTest.kt`: an edit, an inserted row and an inserted column are saved
- `GridEditorScrollTest.kt`: the drags are long enough to scroll and start from a cell on screen

### Results
- 1025 tests across 88 suites, all passed (38s, local Gradle `testDebugUnitTest`); lint: no errors; debug and release builds pass
- 276 instrumented tests across 47 classes, all passed (266s, Android 16 (API 36) x86_64 emulator)
- CI on pull request #58, before the blank rows were kept: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.11] - 2026-12-17 13:51 IST

Sheets with many row heights or merged cells scroll smoothly.

### Fixed
- **Scrolling Spreadsheets**: a sheet with many custom column widths, row heights or merged cells scrolls smoothly. Every visible cell went through all of them on every frame

### Tests
- `GridGeometryTest.kt`: column and row positions, the visible range, and the merged cells in it
- `GridEditorScrollTest.kt`: cells, row numbers and merged cells after a scroll

### Results
- CI on pull request #59: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.10] - 2026-12-17 13:51 IST

Pictures no longer stall scrolling.

### Fixed
- **Pictures in Word and PowerPoint**: pictures are read in the background at about the size they are shown, and kept for when they come back into view. A 12 MP photo was read at full size in the middle of scrolling, took 48 MB, and was read again each time

### Tests
- `PictureCacheTest.kt`: the size a picture is read at, its size from the header alone, and pictures served from the cache

### Results
- CI on pull request #57: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.9] - 2026-12-17 13:51 IST

Long Word documents open and type without stalls.

### Changed
- **Undo in Word**: typing in one paragraph is undone as one step until a pause of 1.5 seconds, as in PowerPoint. Each letter was a step of its own, so 30 letters used up the history

### Fixed
- **Long Word Documents**: the document is prepared in the background when it opens, and a keystroke copies and counts only its own paragraph. Each one copied the whole document and counted all its words

### Tests
- `WordEditorViewModelTest.kt`: which keystrokes share an undo step, undo of only the changed blocks, and the word and character totals

### Results
- CI on pull request #56: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.8] - 2026-12-17 13:51 IST

Reading a long PDF no longer fills memory.

### Fixed
- **Memory in Long PDFs**: the text of the last 20 pages and the links and annotations of the last 100 are kept, and read again when needed. They were kept for every page ever shown, on the order of 100 MB for a manual of 1,000 pages

### Tests
- `PageWindowTest.kt`: which pages are kept, and glyph boxes read back as they were

### Results
- CI did not run on pull request #61, which was opened against another pull request's branch. The run for 0.2.1.12 covers it

## [0.2.1.7] - 2026-12-17 13:51 IST

PDF pages scrolled back to show at once.

### Fixed
- **Scrolling Back in a PDF**: pages already drawn are kept, within an eighth of the app's memory, and show at once. They were drawn again behind a spinner each time
- **Scrolling On in a PDF**: the next two pages and the previous one are drawn ahead once the pages on screen are done
- **Pages That Are Not A4**: a page waiting to be drawn takes its own shape, so the list no longer jumps at landscape or tall pages. A page turned just before a save keeps its new shape

### Tests
- `PageCacheTest.kt`: what is kept, what goes first, and the shape a page falls back to
- `PdfPageCacheInstrumentedTest.kt`: page shapes, pages kept and drawn ahead, an edited page drawn again, and a save that interrupts the reading of the shapes

### Results
- CI did not run on pull request #60, which was opened against another pull request's branch. The run for 0.2.1.12 covers it

## [0.2.1.6] - 2026-12-17 13:51 IST

Find no longer slows typing.

### Changed
- **Match Count**: find stops counting at 10,000 matches and shows `1/10000+`. Replace all still replaces every match
- **Long Searches**: the find bar says it is searching when a search takes more than a moment, unless it already shows a note
- **Replace After an Edit**: when the text no longer holds the match, Replace changes nothing and says the text changed, with regex off as well as on

### Fixed
- **Find in Large Documents**: the Word, EPUB, PowerPoint, Excel, CSV and text editors search in the background, once typing in the find field pauses. The search ran in the way of every keystroke
- **Regex That Never Ends**: a pattern that would run for minutes no longer freezes the app; a new query replaces it

### Tests
- `FindSearchTest.kt`: when a search runs, what it keeps meanwhile, the limit, a regex that never ends, and a note in the bar that a slow search leaves alone
- `FindInLimitTest.kt`, `TextFinderTest.kt`: the limit across segments, stopping a search, and a match the text no longer holds

### Results
- CI did not run on pull request #63, which was opened against another pull request's branch. The run for 0.2.1.12 covers it

## [0.2.1.5] - 2026-12-17 13:51 IST

Long EPUB chapters open and scroll quickly.

### Fixed
- **Long EPUB Chapters**: only the paragraphs near the screen are built. A chapter built every paragraph at once and went through all of them again at each keystroke
- **Pinch in the EPUB Reader**: the chapter is scaled as drawn while the fingers move, and the text takes its new size once when they lift

### Tests
- `PinchAnchorTest.kt`: the item under a pinch, also between two items and past the last

### Results
- CI did not run on pull request #55, which was opened against another pull request's branch. The run for 0.2.1.12 covers it

## [0.2.1.4] - 2026-12-17 13:51 IST

A pinch in the PDF viewer is smooth.

### Fixed
- **Pinch in the PDF Viewer**: pages are scaled as drawn while the fingers move and laid out once when they lift, and the place under the pinch stays where it was. Every frame laid out all visible pages and measured their text again, which stuttered on pages with much text

### Tests
- `ZoomStateTest.kt`, `PinchAnchorTest.kt`: the pinch in progress, its limits, and where pages and rows land when it ends

### Results
- CI on pull request #54: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.3] - 2026-12-17 13:51 IST

The first PDF opens sooner.

### Fixed
- **First PDF After Starting Kern**: the phone's fonts are handed to the PDF engine while the file is copied, not after it, so the first page waits for the longer of the two instead of both

### Tests
- `PdfEditSessionAlongsideTest.kt`: the two run side by side, and a failure of either is reported as it was

### Results
- CI did not run on pull request #62, which was opened against another pull request's branch. The run for 0.2.1.12 covers it

## [0.2.1.2] - 2026-12-17 13:51 IST

A PDF is copied once when it opens.

### Fixed
- **Opening a PDF**: the file is copied into the cache once, not twice. The second copy is made at the first edit, so a PDF that is only read takes half the storage and opens sooner

### Results
- CI on pull request #53: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.1] - 2026-12-17 13:51 IST

A text file that is too large is refused at once.

### Fixed
- **Large Text Files**: the text editor refuses a file over 8 MB by its size, before reading it. It read the whole file first, which took long for a large log and crashed the app when the file did not fit in memory. Where the size is missing or wrong, reading stops just past 8 MB

### Tests
- `DocumentIoLimitTest.kt`: files at, over and past the limit, and providers that report no size or a wrong one
- `TextEditorViewModelTest.kt`: a file one byte over 8 MB is refused and one of exactly 8 MB opens

### Results
- CI on pull request #52: 5 checks, all passed (unit tests, lint, debug build, release build, release notes script)

## [0.2.1.0] - 2026-12-13 22:40 IST

Kern Android speaks 131 languages.

### Added
- **Languages**: the interface comes in 131 languages, English included, and many can also be picked in a regional variant. Each script is its own row (Serbian in Cyrillic and in Latin, for example). Settings > Language opens a searchable list showing each language by its own name and its English name; on Android 13 and later the system's per app language screen offers the same list. The chosen language applies on every supported Android version, including where the system has no data for it
- **Machine Translation, Said Plainly**: every translation was generated by a large language model. 42 languages are marked `Low confidence` in the list, and the language screen says their text may read oddly. When the phone itself is set to one of the 14 least certain, Kern asks once whether to keep that language or use English
- **Right to Left Languages**: in Arabic, Hebrew, Persian, Urdu and the other right to left languages, the app is laid out from the right. Documents keep their own direction: PDF pages, slides, grids and Word tables follow the file, not the app
- **Text Direction from the File**: Word, PowerPoint, Excel and EPUB text is shown in the direction the file saves for it (paragraph, table, sheet, cell or book), and new text, rows, columns and slides take the direction of their neighbours. CSV, plain text and Markdown go by each line's or cell's first letter; CSV columns stay left to right
- **Text a PDF Render Leaves Out**: when a page is drawn without some of its text, because a font is not available or lacks a letter, a notice above the pages names each font once. A PDF drawn by the system's renderer (when the engine cannot open the file) shows no such notice
- **Translations from the Community**: a Translation issue form, Discussions > Translations, and a Translations section in the README and CONTRIBUTING.md say how to correct a translation or offer a review

### Changed
- **PDF Engine**: kernkraft 0.2.7.0 (from 0.2.6.1)
- **English Text**: British spelling, and every label in Title Case
- **What Stays in English**: licence texts and the Notices screen's content, text that comes from kernkraft or another library, the placeholder text written into new documents, file name suffixes, format names, and the folder names Documents and Downloads, which are the names on disk
- **Error Messages**: Kern's own messages about files, saving and the PDF engine are translated; a message from the system or a library is shown as it comes
- **Section Labels**: capitalised by the rules of the app's language; Georgian labels are never capitalised
- **EPUB Chapter Label**: shows the chapter title as the book writes it, not upper cased
- **Long App Text**: a label, file name or setting too long for its place is one line that scrolls sideways under a finger, instead of ending in an ellipsis. Document content is unchanged
- **File List Times**: "5 minutes ago", "Yesterday" and the rest read in every app language (in many they showed `-20 min` or English words). A date in a language the phone has no date data for is written as 2025-12-05
- **Fonts**: Kern's bundled fonts are made for the Latin alphabet. In some languages a letter they lack comes from the phone's fonts
- **Unnamed Files**: a file whose name the phone does not give is called "document" in the app's language
- **Word Status Line**: `Page 1 of 1` is gone
- **Word Tables with Merged Cells**: columns cannot be added or removed in a table with merged cells, nor rows when cells are merged vertically; the buttons are off and the table says why
- **Footnote and Endnote References in Word**: each shows as one raised marker character
- **Releases**: a release is published only for the newest of several version tags pushed together, and its notes list every version since the previous release. A tag that does not match the app's version publishes nothing

### Fixed
- **Release Build and Word Files**: the minified release build opened no .docx file. The APKs published so far were debug builds and were not affected
- **Saving Word Files**: an edit after a paragraph holding a picture and text was saved over the wrong paragraph; typing or moving the cursor stripped a paragraph's formatting; an edit dropped links, fields, footnotes, highlight and other formatting Kern does not show; a table edit rewrote every cell, duplicating a cell with two paragraphs; a deleted column stayed; added and deleted rows left cell formatting behind; undo did not undo paragraph formatting in the saved file; typing into an empty document was not saved. Only the characters that changed are written now
- **Fonts in Word and PowerPoint**: editing text leaves each run's fonts as the file has them. A Word edit could put one font name over all four, East Asian included, and a slide edit could change its Latin font alone
- **Word Table Cells in Content Controls**: cells and rows inside content controls show and can be edited. Protected, data-bound and checkbox cells are read-only, and an added row or cell is plain
- **Word Files with Values the Format Does Not Allow**: a file with such a list number, list level, alignment or indent opens instead of failing with `Invalid integer value`. List number 0 is no list, a bullet list without a level reads as bullets, and an indent with a unit is read
- **Word Indents and Tables**: an indent written as `w:start` shows; merged cells are drawn at their width and grid columns are counted
- **Saving EPUB Files**: a second save in one session wrote the book without the first save's edits, and the screen went back to the old text after a save; text typed during a save was dropped; an edited block lost its links, emphasis, note references, pictures and line breaks; editing a list item removed the list or the paragraphs inside it and showed its text twice; an edited chapter's XML declaration became a comment; a chapter not in UTF-8 was read and saved wrongly; a chapter with an empty `<title/>` showed no text. A line break shows as a new line and Enter saves one
- **EPUB Titles**: a title reads in its own direction
- **Saving Excel Text Kept in the Cell**: in a file that keeps text inside the cell (inline strings), typed or cleared text was not saved although `Saved` was shown. Typed text such as `3D` or `NaN` stays text; it became the number 3 or an error
- **Slide Line Spacing**: paragraphs in a text box were spaced almost twice as far apart as in PowerPoint, so the last lines of a full box were cut off
- **Organise Pages**: a page can be dragged to another row, and held at the top or bottom edge to scroll further. Only a drag along a row worked
- **A File That Fails to Open**: keeps its name in the title
- **Formula Cells**: in the spreadsheet editor a cell holding a formula is read-only, and says so under the formula bar. Typing over a formula was taken, `Saved` was shown, and the formula stayed

### Tests
- `i18n/`: the language list, language tags, likely scripts, search, the closest language for a phone's setting, the chosen language on every Android version (`AppLocaleTest.kt`, `AppLocaleInstrumentedTest.kt`, `RegionPickInstrumentedTest.kt`, `LocaleConfigTest.kt`), capitals, relative times, and the low confidence notice
- `TranslationValidatorTest.kt`, `StringResourcesTest.kt`: every language folder has every string, with the same placeholders, plurals and markup as English, under the folder name the registry gives
- `HardcodedStringsTest.kt`: no interface text outside the string resources, except an allowlist with reasons
- `LowConfidenceDialogTest.kt`: the first launch question in a low confidence language
- Text direction: `PptDirectionTest.kt`, `WordDirectionTest.kt`, `ExcelDirectionTest.kt`, `EpubDirectionTest.kt`, `MarkdownDirectionTest.kt`, and on a device `PdfPageDirectionTest.kt`, `PptSlideDirectionTest.kt`, `WordTableDirectionTest.kt`, `GridEditorDirectionTest.kt`, `FastScrollBoxDirectionTest.kt`
- Saving: `WordSaveInstrumentedTest.kt`, `EpubEditorSaveTest.kt` (3000 random edits included), `EpubSaveInstrumentedTest.kt`, `WordControlsTest.kt`, and Word, PowerPoint and Excel save cases in the existing suites
- `LeftOutNoticeTest.kt`, `PdfLeftOutInstrumentedTest.kt`: the notice for text a render leaves out
- `ScrollingTextTest.kt`, `ScrollingTextInstrumentedTest.kt`: long app text scrolls in both directions and a tap reaches the row
- `GridEditorFormulaTest.kt`: a formula cell takes no typing and says why
- `PptLineSpacingTest.kt`, `PptCellTextTest.kt`, `SectionLabelTest.kt`, `EpubChapterLabelTest.kt`, `OrganisePagesActionsWidthTest.kt`, and two Organise pages drags across rows
- `test_changelog_section.py`: release notes taken from this file

### Results
- 945 tests across 77 suites, all passed (28s, local Gradle `testDebugUnitTest`); lint: no errors
- 268 instrumented tests across 45 classes, all passed (193s, Android 16 (API 36) x86_64 emulator)

## [0.2.0.2] - 2026-12-08 22:23 IST

Saving a presentation changes only what was edited.

### Changed
- **Links and Fields in Slides**: text typed at either end of a link is not part of the link. Changing part of a field's text, such as a slide number, makes it plain text
- **New Text in Right to Left Decks**: a new text box or slide takes the direction set on the deck's existing text

### Fixed
- **Saving New Text Boxes and Slides**: a presentation could not be saved once a text box, or a slide with any layout but Blank, had been added
- **Undo of Slide Changes**: undoing an added, deleted, moved or duplicated slide, or an added text box, was not carried into the saved file. A slide whose deletion was undone was still deleted, and edits after an undone insert were saved to the wrong slide
- **Editing a Text Box**: an edit dropped links, fields and formulas, turned line breaks into paragraphs, gave all the text the first part's formatting, replaced theme colours and inherited alignment with fixed ones, and saved text shrunk to fit its box at the smaller size. Only the text and formatting that were changed are written now
- **Deleting a Paragraph**: the paragraph after it took its indent level and bullet
- **Clearing a Filled Shape**: later edits on the same slide were saved to another shape or lost
- **Paragraph Alignment**: a line break shifted the alignment of the paragraphs after it, and aligning with the cursor at the start of a paragraph also aligned the one before
- **Placeholders**: text typed into an empty or cleared placeholder did not take the placeholder's formatting
- **Duplicated Slides**: a duplicate could lose a picture or a link, and shared its speaker notes with the original. It now has its own copy
- **Presentations With No Slides**: what was typed on the slide shown was not saved

### Tests
- `PptEditorSaveTest.kt`: presentations opened, edited, saved and read back: links, fields, formulas, line breaks, formatting, paragraphs, placeholders, undo and redo, duplicates, new slides and text boxes
- `TextDifferenceTest.kt`: finding the text an edit left alone
- `PptRichTextTest.kt`: alignment at the start of a paragraph, line breaks
- `PptSaveInstrumentedTest.kt`: new text boxes, every slide layout, duplicates and typing, saved on a device

### Results
- 564 tests across 49 suites, all passed (13s, local Gradle `testDebugUnitTest`); lint: no errors
- 158 instrumented tests across 24 classes, all passed (84s, Android 16 (API 36) arm64 phone)

## [0.2.0.1] - 2026-12-08 18:53 IST

PDF text that was left out on screen is drawn again.

### Changed
- **PDF Engine**: kernkraft 0.2.6.1 (from 0.2.4.0)

### Fixed
- **PDFs from pdfLaTeX**: documents using the `T1` font encoding with `cm-super` fonts showed almost no text
- **Fonts a PDF Does Not Embed**: sans and monospaced text (Helvetica and Courier, for example) was not drawn on devices without the font families the engine looked for. It now uses the device's fonts. Symbol and ZapfDingbats still need to be embedded
- **Font for Changed or New Text**: when the page's own font cannot show it, a text font is chosen before any other, where a decorative one could be picked
- **Missing Letter Message**: when no font could show the text, the message could name a letter the device can show

### Tests
- `PdfNonEmbeddedFontInstrumentedTest.kt`: sans, serif and monospaced text in fonts the file does not embed is drawn
- `PdfEditorTextEditInstrumentedTest.kt`: the missing letter case uses a code that no system font fills

### Results
- 520 tests across 47 suites, all passed (10s, local Gradle `testDebugUnitTest`); lint: no errors
- 154 instrumented tests across 23 classes, all passed (75s, Android 16 (API 36) arm64 phone)
- The 148 PDF and bridge instrumented tests, all passed on an Android 8.0 (API 26) x86_64 emulator

## [0.2.0.0] - 2026-11-27 10:42 IST

### Added
- **PDF Editor** (closes #33): PDFs are now edited in place, not only viewed. Every PDF feature now runs on [kernkraft](https://github.com/verycareful/kernkraft), a Rust PDF library, through the JNI bridge in `src/pdf-bridge/`. Edits are appended to the file as an incremental update, so the bytes already in the file are never rewritten
  - **Actions Menu**: the PDF top bar holds Find, Tools, Save compacted copy and one row per editing mode; Undo and Redo appear beside it once there is an edit. Every action is one undo step
  - **First-Edit Warning**: the first edit of a file asks first ("Editing changes this file"), with Save a copy first, Edit without a copy and Cancel. A copy is saved as `<name> (original).pdf`, never over an existing file
  - **Save**: the edits are appended to the file, read back and checked before they count as saved. A file changed by another app since it was opened is not written over; a provider that truncates instead of appending is put back from Kern's working copy, and Kern says so if it cannot be. Export a copy writes the edited state
  - **Organise Pages** (Tools): a thumbnail grid of the document. Tap to select; press, hold and drag to move a page; rotate left or right and delete act on the selection. Delete asks first and is refused when every page is selected
  - **Mark Up Text**: highlight, underline or strike out text. Press and hold, then drag; both ends of the selection have handles. Colours for each kind
  - **Draw**: freehand ink with a choice of colour and width. One finger draws; a second finger leaves the stroke and pans or zooms. Strokes drawn while an edit is running go in right after it, each its own undo step
  - **Notes**: tap an empty place to add a note, tap a note to open and edit it. A highlight, underline or strikeout can also carry a note
  - **Annotation Selection**: tap an annotation to choose it, then recolour, move (drag it), change its text or delete it from the bar at the foot of the page. Form fields and links are never chosen (a link tap still follows the link); an annotation the file locks can be read but not changed, and the bar says why
  - **Edit Page Text**: tap text on a page to change it in a field laid over it, then Apply, Remove text or Cancel. A paragraph whose lines wrap is edited as one paragraph. Both sides of the box can be dragged: the left side moves it, the right side sets its width. A tap outside the field applies what was typed. Letters the page's font lacks are drawn with a font from the device, and Kern says which font was used. Text Kern cannot change safely (drawn as pictures of letters by a Type 3 font, vertical, part of a tagged form, and others) is outlined differently and a tap says why
  - **New Text on a Page**: in Edit page text, tap an empty place to add text. The box is as wide as the page's text column and its width can be dragged, snapping to the widths of the page's paragraphs; chips choose one of the page's fonts and a size (8 to 36 pt, 12 pt on a page with no text)
  - **Repaired Copy**: a damaged PDF that can be read only by rebuilding its index cannot be edited in place without risk, so an edit offers to save a repaired copy as a new file and open it for editing. The damaged file is not changed. Save compacted copy works on such a file too
- `docs/architecture.md`: the PDF editor, the edit session, incremental save and the bridge

### Changed
- **PDF Pages**: kernkraft draws every page, so annotations and ink show on every supported Android version. The system's PDF renderer is used only when kernkraft cannot open the file
- **PDF Find, Text Selection and Links**: they now work on every supported Android version, not only Android 15 and later. The text is read once the document is showing; find says "Getting the text ready" until then, and names the pages whose text could not be read
- **Editor Titles**: the title in every editor's top bar is one line that scrolls sideways instead of ending in an ellipsis
- **Keyboard**: the window resizes to the space the keyboard leaves instead of panning, so the top bar stays on screen and a field at the foot of a page stays in view
- **Merge and Extract**: their output always gets a new name and never replaces a file; Extract refuses a range past the last page
- **Settings and Notices**: the PDF engine row names kernkraft; the notices list kernkraft, its bundled material and the Rust crates linked into it
- The repository is now [verycareful/kern-android](https://github.com/verycareful/kern-android), and the product is called Kern Android

### Fixed
- **PDF Working Copies**: working copies a crash left in Kern's cache are deleted when the next PDF opens

### Tests
- **Bridge** (`KernkraftPdfTest.kt`, `KernkraftSessionTest.kt`, `PdfDateTest.kt`): answers parsed, each edit's wire form, pages, text lines and blocks, wrapped and ended lines, search, links, annotations with their flags, page fonts, PDF dates
- **Editing Rules**: `FirstEditGateTest.kt`, `OriginalCopyTest.kt`, `FileStampTest.kt`, `OrganisePagesModelTest.kt`, `TextMarkupModelTest.kt`, `AnnotationSelectionModelTest.kt`, `TextEditModelTest.kt`, `SystemFontsTest.kt`, `SessionFoldersTest.kt`, `PdfRangeSpecTest.kt`, `UnreadPagesMessageTest.kt`
- **On a Device** (`tests/instrumented/`): the bridge on real native libraries; the edit session's save, including providers that truncate, cannot be put back or have no append mode, and a file changed outside; organising pages; the text layer; marking, ink and their undo; notes and annotation selection, including links, form fields, stamps and locked notes; text editing and new text; the repaired copy; marking after a zoom; whole-screen tests of the bars, fields and gestures

### Results
- 520 tests across 47 suites, all passed (10s, local Gradle `testDebugUnitTest`); lint: no errors
- 151 instrumented tests across 22 classes, all passed (79s, Android 16 (API 36) x86_64 emulator, `connectedDebugAndroidTest`)

## [0.1.14.3] - 2026-11-03 18:47 IST

### Fixed
- **File Actions in Grid Layout** (closes #38): in grid layout a file's actions (pin, share, delete, details) could not be reached, since only the list layout's rows had a menu button. Every grid tile, and every pinned card in Recent, now has the same menu button at its bottom right

### Results
- 363 tests across 34 suites, all passed (10s, local Gradle `testDebugUnitTest`); lint: no errors

## [0.1.14.2] - 2026-11-03 18:37 IST

### Added
- **Clear Find Field**: the find bar keeps its search between openings, and the find and replace fields now each show a clear button while they hold text. Tapping it empties the field, which clears the matches and their highlights as deleting the text by hand does

### Results
- 363 tests across 34 suites, all passed (10s, local Gradle `testDebugUnitTest`); lint: no errors

## [0.1.14.1] - 2026-11-03 09:50 IST

### Fixed
- **Files That Would Not Open** (closes #35): a file opened from another app whose address carries escaped characters, such as a Gmail attachment, failed with a permission denial, and so did any file whose name contains `#`, `%` or `?`. The address was decoded twice on its way to the editor, which turned an escaped `#` into a real one and named a different file from the one Kern had been given access to. It is now decoded once (`DocumentIo.fromRouteArgument`), in every editor
- **Markdown Preview Scroll Indicator**: with Kern on Light and the system in dark mode, the preview's own scroll indicator was pale on the white page and could not be seen; it now follows Kern's theme

### Tests
- **Route URIs** (`RouteUriTest.kt`): a Gmail attachment address keeping its escaped `#` and query, a storage document keeping its escaped separators, a file name containing `#`, a blank argument
- **Editors** (Robolectric): the CSV, Excel, Word, PowerPoint, EPUB and text editor tests open their file with the address as the editor receives it

### Results
- 363 tests across 34 suites, all passed (8s, local Gradle `testDebugUnitTest`); lint clean

## [0.1.14.0] - 2026-11-02 17:05 IST

### Added
- **Find and Replace** (`src/shared/find/`, `src/shared/ui/FindBar.kt`): a magnifier in every editor's top bar, left of Save, opens a find bar under the top bar with the match count, previous and next, a match case toggle (Aa, on by default) and a regex toggle (Regex, off by default). Where the format can be edited, a Replace switch shows a replace field with Replace and Replace all. An empty replace field deletes what it matches, and says so before anything is pressed: the field reads "Empty: matches are deleted", the buttons read Delete and Delete all, and the result says how many were deleted. Every match is highlighted and the current one more strongly; moving between matches scrolls to the current one. With regex off, the find text and the replacement are both taken literally; with regex on, `^` and `$` match at line boundaries and the replacement takes `$1` and `${name}` group references. An invalid pattern or a replacement naming a missing group says so in the bar and changes nothing. Back closes the bar before it leaves the editor
  - Text and Markdown source: Replace and Replace all are each one undo step
  - Markdown preview: find only, with the WebView's own search, which ignores case and regex, so those toggles are greyed out
  - CSV and Excel: every cell, across every sheet of a workbook; moving to a match switches to its sheet, selects its cell and scrolls it into view. An Excel formula cell is found but not replaced, since writing its text back would turn the formula into plain text; Replace all reports how many it skipped
  - Word: paragraphs and table cells; replacements keep the formatting of the text they replace, and Replace all is one undo step. The find and replace button moves from the formatting toolbar to the top bar
  - PowerPoint: every text box on every slide; moving to a match shows its slide and selects its text box; replacements keep their formatting, and Replace all is one undo step
  - EPUB: every chapter; moving to a match opens its chapter and scrolls to it
  - PDF: find only. Every page is searched a moment after typing stops and matches are boxed over the page; the search ignores case and regex. Needs Android 15 or later, where the system can read a PDF's text; on older Android the bar says so
- **PDF Text Selection**: long-press a page's text for Android's own text selection: drag the handles, then Copy or Select all from the menu. The page's text is laid invisibly over its picture, line by line, so the selection follows the printed lines. Android 15 or later
- **PDF Links**: tapping a link follows it. A link to another page scrolls there; a web, mail or phone link first asks, showing the whole address, and opens only in the app the system picks, so Kern itself still makes no network requests. Android 15 or later; an internal link reaches Kern only when the PDF writes it as a GoTo action
- `docs/architecture.md`: find and replace, and the PDF text layer behind find, selection and links

### Changed
- **Markdown Preview Links**: tapping a web, mail or phone link in the preview asks first, showing the whole address, as PDF links do (`src/shared/ui/OpenLinkDialog.kt`)

### Fixed
- **Word Replace**: replacing text no longer strips the formatting of the paragraph it is in
- **Word Find Highlight**: typing in a paragraph while find was open kept the match highlight in that paragraph after find closed; the saved file was not affected

### Tests
- **Find Engine** (`TextFinderTest.kt`): literal and regex compiling, invalid patterns, match case and Unicode case folding, non-overlapping and empty matches, line anchors, replacing one match and all, literal `$` and `\` with regex off, numbered and named groups, escaped `$`, missing groups and a trailing `\` refused, lookbehind seeing the text before a match, a stale match refused
- **Styled Replace** (`AnnotatedReplaceTest.kt`): a replacement taking the style of the first character it replaces, styles before and after shifting correctly, replacing across a style boundary, paragraph styles and string annotations following the text, replacing all keeping each match's style, group expansion, deleting a match
- **Find Bar State** (`FindStateTest.kt`): defaults, opening and closing, wrapping between matches, clamping when matches shrink, restarting on a new query or toggle, when the editor is asked to reveal a match, the bar's messages, segment search
- **Grid Search** (`GridSearchTest.kt`): sheet, row and column order, matches never spanning cells, replace all per cell, locked cells skipped and counted, groups per cell, a bad replacement refused
- **Editors** (Robolectric): `TextEditorViewModelTest.kt` (source matches, the preview's count, replacing one and all as single undo steps, a bad replacement changing nothing), `ExcelEditorViewModelTest.kt` (every sheet, formula cells refused and skipped, formula cells following inserted rows and columns, a formula cell edited by hand becoming replaceable), `WordEditorViewModelTest.kt` (paragraphs and tables in order, bold kept through Replace and Replace all, one-step undo, a table cell, match case on by default), `PptEditorFindTest.kt` (every slide, revealing a match's slide, bold kept, one-step undo), `EpubEditorViewModelTest.kt` (every chapter, replacing in a chapter not on screen, replacing back to the original clearing the edit)
- **Excel Formula Cells** (`ExcelDocumentTest.kt`): formula cells reported per sheet
- **PDF Links** (`PdfLinkTest.kt`, `ExternalLinksTest.kt`): which link a tap lands on, and which link schemes are offered to other apps
- **PDF Text Lines** (`PdfTextLinesTest.kt`): pairing a page's text with its line boxes, dropping blank lines, one block when they disagree

### Results
- 359 tests across 33 suites, all passed (7s, local Gradle `testDebugUnitTest`); lint clean

## [0.1.13.0] - 2026-11-01 12:48 IST

### Added
- **Fast Scroll Bar** (`src/shared/ui/FastScrollbar.kt`): a vertical swipe along the right edge of a document shows a scroll bar; dragging moves through the document from the current position, so showing the bar never jumps it. The bar fades out 1.5 s after the finger lifts and never while a finger is on it. Taps, long presses, sideways swipes and pinch zoom near the edge still reach the document. In PDF, Word, the text and Markdown editor, the Markdown preview (whose own scroll indicator is hidden while the bar shows), EPUB (within the open chapter) and CSV and Excel (rows; dragging stops a fling in progress). PowerPoint shows one slide at a time and has no bar
- **Go to Page** (`src/shared/ui/GoToPageDialog.kt`): tapping the page counter in PDF, the slide counter in PowerPoint or the chapter counter in EPUB opens a dialog that takes a number and jumps there. A blank field, a number outside the document or anything that is not a whole number is refused under the field, never clamped
- `docs/architecture.md`: moving through a document (the fast scroll bar, its scroller adapters and go to page)

### Changed
- **EPUB Chapters**: every chapter opens at its beginning, whether reached by the arrows, the contents or go to chapter; the previous chapter's scroll offset no longer carries over
- **Markdown Edit and Preview Switch**: its show-then-fade behaviour is shared with the fast scroll bar (`src/shared/ui/AutoHide.kt`); it behaves as before
- **Release Notes**: a GitHub Release now shows the debug build note followed by that version's section of `CHANGELOG.md`, in place of generated notes. A tag with no section in `CHANGELOG.md` fails the release before anything is published

### Tests
- **Fast Scroll Geometry** (`FastScrollMathTest.kt`): position from offset and back, clamping, content that fits on screen, a scroller that does not report its viewport, list position estimated from the items on screen and its inverse, a single page taller than the screen, empty lists, thumb length with its floor, thumb offset, dragging relative to the start
- **Go to Page Input** (`PageNumberTest.kt`): numbers in range, spaces and leading zeros, zero, past the end and overflowing numbers, negatives, decimals, words and two numbers, a blank field named by its unit, nothing to go to, a single page

### Results
- 274 tests across 22 suites, all passed (21s, local Gradle `testDebugUnitTest`); lint clean

## [0.1.12.0] - 2026-10-31 22:46 IST

### Added
- **Markdown Editor** (`src/editors/text/`): opens `.md`, `.markdown`, `.mdown`, `.mkd`, `.mkdn`, `.mdwn` and `.mdx` files as raw Markdown with Edit and Preview modes; Markdown files open in Preview. A small Edit and Preview switch floats over the top corner of the document and fades out once the document has been still for a moment; scrolling or touching the document brings it back. The source is set in IBM Plex Mono and coloured as you type (headings, emphasis, code, links, lists, quotes, maths, HTML), and a toolbar inserts or toggles bold, italic, strikethrough, inline code, headings (cycling `#` to `######`), bulleted, numbered and task lists, quotes, links, images, code blocks, tables and rules. Undo and redo cover typing and toolbar edits
- **Markdown Preview** (`src/editors/markdown/`): renders CommonMark with the GitHub additions: tables with column alignment, task lists, strikethrough, autolinks, footnotes (including inline `^[...]`), alerts (`> [!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`), heading anchors with in-page links, YAML front matter shown as a table, raw HTML (`<details>`, `<kbd>`, `<sub>`, `<sup>`, `<mark>`, `<img width>` and the rest), `$...$` and `$$...$$` maths and `math` fences typeset with KaTeX, `mermaid` fences drawn as diagrams (including ELK layouts and mindmaps), fenced code coloured by language with highlight.js, and `:shortcode:` emoji. Images beside the file (including `../` paths) are shown; web images show a labelled placeholder. Text is set in Outfit and code in IBM Plex Mono, Kern's own faces, bundled with the preview; light and dark themes follow the app. Web, mail and phone links open in the app the system picks
- **Plain Text Editor**: `.txt`, `.text`, `.rst` and `.org` files open in the same editor with undo and redo; a file sent as `text/plain` whose name ends in a Markdown extension gets the preview
- **Faithful Saving** (`TextDocument.kt`): files are saved in the encoding they were opened in (UTF-8, UTF-8 or UTF-16 with a byte order mark, or ISO-8859-1 for bytes that are not valid UTF-8), keeping the byte order mark and the line endings (LF, CRLF or CR), so an unedited file is written back byte for byte; the unsaved mark clears when edits are undone back to the saved text
- **Open With**: Kern is offered for `text/markdown`, `text/x-markdown`, `text/plain`, `text/x-rst` and `text/org` files, and the file browser lists and filters Markdown and text files
- **Notices** (Settings, under License): lists the open source software in Kern, grouped by library, with the licence of each and its full licence text on tap. The build collects the licence and notice files from every library and the licence named in its POM, falls back to the project's own licence file (`licenses/libraries/`) or the standard text (`licenses/common/`, from SPDX), and adds the bundled fonts and preview assets listed in `licenses/index.tsv`
- `sample-files/kern-sample.md`: a sample exercising every construct the preview renders
- Bundled preview assets under `assets/preview/`: Outfit and IBM Plex Mono (OFL, as in `licenses/fonts/`), KaTeX 0.19.0 (MIT) with its fonts, Mermaid 12.2.0 (MIT), highlight.js 11.12.0 (BSD-3-Clause) and the gemoji 8.1.0 shortcode list (MIT); licence texts in `licenses/preview/`
- commonmark-java 0.30.1 (BSD-2-Clause) with its tables, strikethrough, alerts, task list, autolink, footnotes, heading anchor and YAML front matter extensions
- `scripts/mermaid/`: builds the Mermaid bundle from a pinned lockfile with elkjs 0.12.1, used under GPL-3.0-or-later (Mermaid's own bundle carries elkjs 0.9, licensed EPL-2.0 only); the build stops if any bundled package has a licence outside an AGPL-compatible allowlist, and writes `licenses/preview/Mermaid-bundle-NOTICES.txt` with the licence of each of the 69 bundled packages. Rebuilding gives an identical file
- `README.md`: Markdown and plain text formats; commonmark-java, KaTeX, Mermaid, elkjs and highlight.js badges; licences of the bundled preview assets
- `docs/architecture.md`: the text and Markdown editor, the preview pipeline and its security model

### Security
- The preview runs in a WebView with no file or content access under a content security policy that admits only the bundled scripts: `<script>` blocks, `on*=` handlers and `javascript:` links written in a document do not run, and only images inlined from the device are loaded, so previewing a document makes no network requests. Kern still declares no network permission

### Tests
- **Text Document** (`TextDocumentTest.kt`): byte-for-byte round trips for UTF-8 with and without a byte order mark, UTF-16LE, CRLF, CR, invalid UTF-8 through ISO-8859-1, empty files and files without a final newline; line endings restored after an edit
- **Markdown Toolbar** (`MarkdownFormattingTest.kt`): wrapping, placeholders and unwrapping for inline marks, italic inside bold, heading level cycling, caret kept in place, list, task and quote marking and unmarking across lines, numbering, links and images with and without a selection, code blocks, tables and rules separated by blank lines
- **Source Colouring** (`MarkdownHighlighterTest.kt`): headings, inline marks, maths and HTML found; nothing coloured inside inline code or fenced code; unclosed fences; list markers, quotes and rules; very large files left plain
- **Markdown Rendering** (`MarkdownRendererTest.kt`): tables, task lists, strikethrough, autolinks, alerts, heading anchors, footnotes, front matter, inline and display maths, prices and escaped dollars left as text, code spans, mermaid and language fences, emoji shortcodes and URLs with ports, raw HTML, which images go through the resolver
- **Preview Page** (`MarkdownPageTest.kt`): the content security policy, scripts included only when needed, dark theme, every referenced asset bundled, the stylesheet using Kern's fonts and bundling every font file it loads
- **Preview Assets** (`MarkdownAssetsTest.kt`): the bundled emoji table and malformed lines; local image inlining through parent folders and encoded names, refusal of missing, non-image and oversized files, image type detection
- **Text Editor** (`TextEditorViewModelTest.kt`, Robolectric): opening in Preview, the preview for plain text named as Markdown, toolbar edits marking the file changed and saving with its own line endings, undoing back to clean, no undo history on open, the preview following edits, a missing file reported; which files get the preview
- **Notices** (`NoticesTest.kt`): reading the notices index and splitting licence texts into paragraphs; every bundled-asset entry pointing at a licence file that exists, and every licence file in the repository either listed or used by the build
- **Formats** (`DocumentFormatTest.kt`, `ThemeTokensTest.kt`): Markdown and text extensions and MIME types, a file name deciding over `text/plain`, a specific MIME type deciding over the name, monograms

### Results
- 251 tests across 20 suites, all passed (24s, local Gradle `testDebugUnitTest`); lint clean

## [0.1.11.2] - 2026-10-31 17:14 IST

### Fixed
- **PowerPoint Fonts**: a run's font name was dropped whenever its text was shown for editing, so every edited shape lost its fonts on save; it is now kept through loading, typing, restyling and realigning
- **New Title Slide**: a slide inserted with the Title layout was saved with its title only; the subtitle the editor shows is now written too
- **New Blank Slide**: a slide inserted with the Blank layout was saved with an empty text box the editor did not show; it now has no shapes. The text each layout starts with is defined once, for both the editor and the file
- **Inherited Picture Positions**: a picture, table, chart or group filling a layout placeholder without geometry of its own had no position; it now takes the placeholder's position from the slide layout, as text placeholders already did
- **Unmoved Shapes Rewritten**: a picture, table or chart with no position anywhere in the file was drawn at a default spot and that spot was written into the file on save, though nothing had moved it; it is now written only once the user moves it

### Tests
- `movePicturePlaceholderWithoutGeometry_writesItsOwnGeometry`: moving a picture placeholder that inherits its geometry writes an explicit position that reads back
- `decorationWithoutGeometry_isUnchangedAtItsFallback_untilMoved`: a shape drawn at the default spot is not a change until it moves

### Results
- 170 tests across 12 suites, all passed (17s, local Gradle `testDebugUnitTest`); lint clean

## [0.1.11.1] - 2026-10-31 16:53 IST

### Tests
- **PowerPoint Theme Resolver** (`PptThemeTest.kt`): colour scheme through the master's colour map, slide and layout colour map overrides and their precedence, `phClr`; `lumMod`, `lumOff`, `tint`, `shade` and `alpha` against hand-computed values, hue kept under `lumMod`; fill, background fill and line style lists addressed by `idx` (0 for none, 1001 and up for backgrounds, past the end); `bgRef` resolved through the slide's colour map; background inheritance slide, layout, master, none; picture backgrounds
- **PowerPoint Rich Text** (`PptRichTextTest.kt`): `mergeEdit` keeps every other run's formatting through a keystroke, styles inserted text from the character before it, applies a pending style to the insertion only, keeps paragraph alignment through typing, Enter inside and at the end of a paragraph, and joining paragraphs; runs to `AnnotatedString` and back for every modelled field; alignment tokens; `alignParagraphs`, `restyleRange`, `styleAt`, `wordAt`
- **PowerPoint Document** (`PptDocumentTest.kt`, rewritten): slide size, paragraphs, alignment, run formatting and theme run colour on read; explicit, universal measure and layout-inherited bounds; inherited text colour through the font reference and the theme; which shapes are editable text and which are pictures, tables, groups and drawn shapes, with style references resolved; `applyRunsToShape` splitting paragraphs, keeping each paragraph's properties (bullet, margin) by index, alignment overrides, keeping unmodelled run properties (language) while writing modelled ones, sRGB colour replacing a theme colour, inherited size left unset; untouched shapes byte-identical after a save; bounds, anchor and decoration bounds write-back, placeholders gaining an explicit transform; insert, delete, move and duplicate slides and their ordering; duplicate then edit then save, and a second save of the result
- **PowerPoint Change Tracking** (`PptEditorViewModelTest.kt`): a loaded shape is unchanged; a caret move or a keystroke reporting the same text is not a change; typing, restyling, realigning, moving and re-anchoring each mark only what they touch; a copied shape keeps its saved state
- **PowerPoint Shape Geometry** (`PptShapeGeometryTest.kt`): every supported preset fills its box; rectangle, rounded rectangle and its radius guide, ellipse, diamond, triangle and its apex guide, line, and the four block arrows with their shaft and head guides, checked by points inside and outside the outline
- Robolectric 4.14.1 as a unit-test dependency, for the geometry tests, which draw through `android.graphics.Path`
- Six tests fail against this version and record defects in 0.1.11.0: per-run font names are dropped when text is shown for editing, so edited shapes lose their fonts on save (`toRuns_ofToAnnotated_roundTripsEveryModelledField`, `mergeEdit_keepsSizeColourAndFontOfARun`); a slide inserted with the Title layout loses its subtitle on save (`insertSlide_title_writesTheTitleAndSubtitleTheEditorShows`); a slide inserted with the Blank layout gets a stray empty text box (`insertSlide_blank_writesNoShapes`, `insertSlide_blank_thenAddTextBox_isTheOnlyShape`); a picture placeholder that inherits its geometry from the layout has no position, and saving moves it (`read_picturePlaceholderWithoutGeometry_inheritsLayouts`)

### Results
- 168 tests across 12 suites: 162 passed, 6 failed, the six listed above (51s, local Gradle `testDebugUnitTest`); lint clean

## [0.1.11.0] - 2026-09-12 18:20 IST

### Added
- **PowerPoint Rich-Text Model** (`PptDocument.kt`, `PptRichText.kt`): run-level model (bold, italic, underline, size, colour, font family) bridged to Compose `AnnotatedString`, with paragraph breaks, paragraph alignment (left, centre, right, justify) and vertical anchor (top, middle, bottom) read from the file, shown, editable and written back
- **Slide Operations**: insert (title, title and content, section header, blank), duplicate, delete and move slides; add text box; layout picker and slide action sheets
- **Editing Tools**: 30-step Undo and Redo with typing coalesced into bursts; formatting applies to the highlighted text, else the word at the caret, else the next text typed; font size, colour and alignment sheets; caret style tracking in the toolbar
- **Move and Resize**: text boxes, pictures, drawn shapes, tables and placeholders can be selected, dragged by a grip and resized by corner handles; positions are written as `a:xfrm`
- **Slide Rendering** (`PptSlideDecorations.kt`, `PptShapeGeometry.kt`): pictures placed or used as a shape fill (cover and crop), tables, preset autoshapes (`rect`, `roundRect`, `ellipse`, `diamond`, `triangle`, `line`, block arrows) with fills, gradients and outlines, and labelled placeholders for charts, SmartArt, groups and undecodable images, each at its real position
- **Theme Resolver** (`PptTheme.kt`): colour scheme, colour map with slide and layout overrides, `lumMod`/`lumOff`/`tint`/`shade`/`alpha`, style matrix references (`fillRef`, `lnRef`, `fontRef`, `bgRef`), linear gradients; drives slide backgrounds (own, layout, master), shape paint and inherited text colour through typed OOXML, with no `java.awt` involvement
- **Slide Viewport** (`PptSlideViewport.kt`): two-finger pinch zoom from fit to 6x with focal-point anchoring and clamped pan; the slide is laid out at its on-screen size so caret, selection handles and text toolbar land on the text at every zoom
- **Layout**: the canvas takes the whole editor area in both orientations; in landscape the controls sit on a 56dp side rail that stays flush with the screen edge and flows its buttons around the camera cutout; the thumbnail rail lives behind a Slides button; toolbar buttons are icon only

### Changed
- Slide size and shape bounds are read through typed OOXML accessors, with placeholder geometry inherited from the slide layout; the regex over serialised XML is gone
- A slide is white unless the file paints it, whatever theme the app is in
- Font families map to the nearest generic Android face for display; the original name is kept and written back
- New slides take the deck's slide size and text colour rather than 16:9 defaults and the app's colours

### Fixed
- Text in existing shapes could not be edited and typing was slow: shape state was not Compose state, so the controlled text field discarded every keystroke
- A keystroke stripped all formatting from the shape, and that plain text was saved
- Every shape was rewritten on save as a single paragraph, losing paragraph breaks, alignment, bullets and spacing; now only shapes whose text, position or anchor changed are written, and paragraphs keep their properties
- Duplicating a slide dropped every non-text shape, and the duplicate lost its own background; edits to a duplicate before saving were not written
- Inserted slides were appended to the end of the deck instead of at their position
- Zoom went to the top left corner only, could zoom out beyond fit, and could not pan
- Slides rendered square; the canvas was scaled twice
- Full-slide backdrops authored as picture-filled autoshapes were invisible and also phantom text boxes; textless filled arrows likewise
- The caret handle appeared at the wrong place and size inside a zoomed slide
- Group shapes, charts and diagrams are shown as labelled outlines rather than dropped

### Results
- 37 tests across 8 suites, all passed (22s, local Gradle `testDebugUnitTest`); lint clean
- Visual inspection on device over USB debugging in both orientations: editing, formatting, move and resize, zoom and pan, backgrounds, autoshapes, duplicate and save round-trip verified against a real deck

## [0.1.10.2] - 2026-08-28 13:43 IST

### Added
- **Dedicated Table Editor Modal** (`TableEditorSheet`): full bottom sheet editor with tap-to-select 2D tile matrix, active tile outline highlight, dedicated cell text input bar (`R{row}:C{col}`), and toolbar controls for inserting/deleting rows and columns at arbitrary positions (+Row Above, +Row Below, -Row, +Col Left, +Col Right, -Col, Done)
- **Table Preview Cards** (`TablePreviewCard`): compact inline table rendering with dimensions, horizontal scroll for wide tables, and an "Edit Table" action button, replacing previous overflowing inline buttons

### Changed
- **Virtualized Document Rendering**: replaced static scroll Column with `LazyColumn` and stable block item keys in `WordPage`, eliminating UI latency when viewing and editing large `.docx` files

### Results
- 37 tests across 8 suites, all passed (19s, local Gradle `testDebugUnitTest`)
- Visual inspection on device: verified smooth scrolling on large documents, tap-to-select table grid, active cell text editing bar, and arbitrary row/column mutations over USB debugging

## [0.1.10.1] - 2026-08-28 13:35 IST

### Tests
- **Word Document Test Suite Expansion** (`WordDocumentTest.kt`): updated hyperlink coverage to verify captured editable text; added test cases for paragraph kind and alignment updates, left indentation twips persistence, and table cell editing with row additions

### Results
- 37 tests across 8 suites, all passed (18s, local Gradle `testDebugUnitTest`)
- Visual inspection on device: verified rich-text formatting, paragraph styles, and table editing over USB debugging; identified that table edit controls overflow horizontally on compact viewports and are restricted to table ends, and large documents exhibit rendering latency (scheduled for a dedicated table editor modal and LazyColumn virtualization in 0.1.10.2)

## [0.1.10.0] - 2026-08-28 13:25 IST

### Added
- **Word Editor Rich-Text Engine**: POI XWPF block and run model over `doc.bodyElements` with non-destructive surgical round-trip serialization
- **Character Formatting Toolbar**: Bold, Italic, Underline, Strikethrough, dynamic Caret style tracking, font size picker sheet, and color palette with 12 theme accents, recent colors, and custom hex slots
- **Paragraph & List Formatting**: Title, Heading 1, Heading 2, and Body paragraph styles; Left, Center, Right, and Justify alignments; Bullet and Numbered lists; Indent increase/decrease
- **Editable Tables**: In-place table cell text editing, dynamic row insertion (+Row), column insertion (+Col), and row/column deletion (-Row/-Col)
- **Embedded Media**: Extraction and inline rendering of document raster images
- **Editing Tools**: 30-step bounded snapshot Undo and Redo history stack; collapsible Find & Replace bar with live match navigation, match counts, and Replace/Replace All; live word and character statistics in document footer

### Results
- 34 of 35 unit tests passed (15s, local Gradle `testDebugUnitTest`). Expected failure in `read_paragraphWithHyperlinkIsNotEditable` because hyperlinks are now editable in Phase 4/5; test suite will be updated in the mandatory tests-only 0.1.10.1 release

## [0.1.9.1] - 2026-08-28 13:08 IST

### Tests
- **Settings Screen Instrumented Coverage** (`SettingsScreenTest.kt`): smoke verification and license dialog display, scroll, and dismissal
- **Settings Persistence Instrumented Coverage** (`KernSettingsTest.kt`): SharedPreferences-backed persistence and state flow for theme mode, accent color, density, and scan toggles
- **Segmented Control Instrumented Coverage** (`KernSegmentedTest.kt`): click handling and index selection
- **Theme & Token Unit Tests** (`ThemeTokensTest.kt`): token resolution, light/dark contrasts, and format color mappings
- **Document Format Unit Tests** (`DocumentFormatTest.kt`): MIME type and file extension matching
- **Spreadsheet Label Unit Tests** (`SpreadsheetLabelTest.kt`): column index to letter label conversions
- **Word Document Unit Tests** (`WordDocumentTest.kt`): block/run model parsing, run formatting preservation, null-safe run attributes, and table index stability

### Results
- All unit and instrumented suites passed in Android Studio; visual inspection and interaction verified on device over USB debugging

## [0.1.9.0] - 2026-06-26 18:55 IST

### Added
- **Design system**: full custom token layer (`KernColorScheme`, `KernTheme`, `KernType`, `KernRadius`, `Density`) over Material 3, with light/dark neutrals, 12 user-selectable accent colours, per-format identity hues, and a locked Soft 6dp radius set
- **Typography**: four bundled font families (Outfit for UI, Quicksand for the wordmark, IBM Plex Mono for metadata, Sora for EPUB reading) shipped as `res/font/*.ttf` with SIL OFL licenses
- **Brand assets**: theme-aware chevron mark and wordmark lockup PNGs (`res/drawable-nodpi/`)
- **Shared UI component library** (`KernComponents.kt`): `KernIconButton`, `KernSegmented`, `FileBadge`, `OnDevicePill`, `SectionLabel`, `KernDivider`, `KernToggle`, `KernTopBar`, `KernBottomSheet`, `SheetActionRow`, `EditorToolbar`, `ToolbarButton`, `ToolbarSeparator`
- **Semantic icon set** (`KernIcons.kt`): Material Outlined mappings plus a custom GitHub vector
- **Settings screen** (`src/settings/`): header, centered brand lockup, accent-soft privacy hero, and grouped surface cards for Appearance (Theme + Density), Accent (12-swatch picker), Files & storage (scan toggles), Privacy & permissions (locked network/analytics, live storage-access status), and About (version, license, source code, PDF engine)
- **Settings persistence** (`KernSettings.kt`): observable SharedPreferences-backed store for theme mode, accent, density, scan-documents, and scan-downloads
- **License viewer**: bundled AGPL-3.0 text (`res/raw/license.txt`) displayed in a full-screen scrollable dialog from the About section
- **About links**: Source code row opens the Kern GitHub repo; PDF engine row opens the Qyra GitHub repo via external intents (no network permission needed)

### Changed
- Reskinned every screen to the new design system: file browser (header, tabs, search, pill chips, list rows, grid cards, sort/actions sheets, empty/permission states), CSV editor, Excel editor (cell ref bar, header tiles, sheet tabs), Word editor (paper page, formatting toolbar), EPUB editor (Sora reading body, chapter nav, TOC sheet), PowerPoint editor (16:9 canvas, thumbnail rail, slide toolbar), PDF editor (page/zoom pills, tools bottom sheet)
- `EditorChrome`: migrated to `KernTopBar` + tokens; added toolbar and extra-actions slots
- `GridEditorScreen`: sunken ref pill, accent header selection, format-hue header tints, bottom `EditorToolbar`, zoom badge
- `FileBrowserScreen`: full reskin with `BrandMark`, `OnDevicePill`, `KernSegmented` tabs, and format-hue integration
- `KernTopBar` now applies `statusBarsPadding()` and `EditorToolbar` applies `navigationBarsPadding()`, fixing the top-bar/status-bar clash across all editors and the settings screen
- `Theme.kt`: rewrote `KernTheme` composable to resolve tokens, project onto Material 3 `ColorScheme` (legacy call sites keep working), and set status-bar appearance
- Navigation: added `Destinations.SETTINGS` route wired from the browser's settings cog

### Fixed
- **Scan toggles are now functional**: `FileScanner` skips a folder whose toggle is off, so its files no longer appear or open in the app
- **Browser no longer rescans on every return**: scans once on first load, on a toggle change, or after a permission grant; returning from a file shows the cached list
- **Storage access status is live**: the Privacy & permissions row reflects the real permission state and lets you tap to grant when missing (previously hardcoded "GRANTED")
- **Status-bar clash**: settings screen, editor top bars, and file viewers now respect system insets
- **Navigation-bar clash**: editor bottom toolbars apply nav-bar padding

### Results
- 15 tests across 5 suites, all passed (Android Studio)
- Build verified in Development Phone using USB debugging; all changes are UI/design, no new automated tests in this release (tests-only 0.1.9.1 is due next)

## [0.1.8.1] - 2026-06-13 19:38 IST

### Tests
- Added `applyEdits_preservesColumnWidthsAndRowHeights` to `ExcelDocumentTest.kt` to cover POI serialization and dimension calculation of custom row heights and column widths.
- Verified removal of `.skill-extracted` from Git tracking tree.

### Results
- 15 tests across 5 suites, all passed (Android Studio)

## [0.1.8.0] - 2026-06-13 19:27 IST

### Added
- Resizable grid columns and rows with explicit spawned drag handles (#12)
- Double-tap auto-resize to fit column/row content lengths
- Support for persistence of grid dimensions in Excel (.xlsx) using Apache POI

### Changed
- Replaced invisible drag boundaries with explicit trailing-edge drag handles for selected headers
- Improved subcompose layout scrolling performance with binary search and offset mapping for dynamic dimensions
- Used `Modifier.zIndex` and non-consuming pointer input for flawless handle rendering and zero-lag sensitivity

### Results
- UI drag handles render perfectly and respond consistently without interfering with 2D grid panning
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`)

## [0.1.7.11] - 2026-06-13 18:45 IST

### Changed
- Audited and updated minor/patch dependencies: `androidx.compose:compose-bom` to `2026.05.01` and `org.apache.poi` to `5.5.1` (closes #11)

### Results
- Build and tests pass with new library versions

## [0.1.7.10] - 2026-06-13 18:35 IST

### Changed
- Refactored `Modifier.clickable` usages on `Surface` components (such as in `FileBrowserScreen`) to use the native `onClick` parameter, adhering to Material 3 standards (closes #8)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`); UI-only change, component interaction and ripples verified manually on device

## [0.1.7.9] - 2026-06-13 18:20 IST

### Changed
- Refactored `mutableStateOf<Int>` to `mutableIntStateOf` across all `ViewModel`s and `GridEditorScreen` to reduce boxing allocations and improve Compose performance (closes #7)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`)

## [0.1.7.8] - 2026-06-13 18:10 IST

### Fixed
- Long or instructional messages (save/export errors, PDF tool errors) now display in a dismissible `AlertDialog` instead of a `Snackbar`. Short transient confirmations ("Saved", "Exported", "Deleted") remain as snackbars. Follows the Material 3 guideline: snackbars are for single-line confirmations only (closes #9)

### Changed
- `PdfEditorViewModel`: split `toolMessage` into `toolMessage` (success, snackbar) and `toolError` (errors/instructional, dialog); added `consumeToolError()`
- `EditorChrome` and `GridEditorScreen`: save/export result callbacks now branch on success (snackbar) vs failure (AlertDialog with title + body)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`); UI-only change, save/export and PDF tool feedback channels verified manually on device

## [0.1.7.7] - 2026-06-07 21:42 IST

### Fixed
- Excel merged cells now render with true visual spanning for every merge shape. A merged region (horizontal, vertical, or cross) appears as a single cell whose size covers the full spanned area: `colSpan * cellWidth` wide and `rowSpan * cellHeight` tall. Non-origin positions inside a merge are not rendered at all (the origin cell covers them), and the spanning cell looks identical to a normal cell, just larger. Clicking anywhere inside it selects the merge origin. Previously every cell in a merged region appeared as a separate, indistinguishable cell (closes #1)

### Changed
- Grid body now renders through a single `SubcomposeLayout` that virtualises both axes together, replacing the `LazyColumn` + per-row `LazyRow` approach. Only cells whose pixel rectangles intersect the viewport are subcomposed; merged origins overlapping the viewport from outside are subcomposed too, so a partially-scrolled span is never blank. This architecture is what makes true 2D merge spanning expressible. Scroll is driven by `detectDragGestures` (both axes move on one finger drag) with per-axis fling via `Animatable.animateDecay`. The frozen column header and row gutter are offset-positioned against the same pixel scroll state

### Results
- 14 tests across 5 suites, all passed (0.987s, local JVM via Gradle `testDebugUnitTest`); merged-cell spanning and 2D scroll verified manually on device with a multi-region `.xlsx`

## [0.1.7.6] - 2026-06-07 11:30 IST

### Changed
- Grid horizontal axis now uses `LazyRow` instead of a plain `Row` with `horizontalScroll`. Only the columns visible in the viewport are composed; off-screen columns are discarded and recycled as you scroll, matching the existing vertical behaviour (`LazyColumn`). The column header and each data row maintain their own `LazyListState` and stay in sync via a bidirectional coroutine effect (closes #2)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`); the laziness improvement is UI/perf behaviour, verified manually on device

## [0.1.7.5] - 2026-06-07 11:22 IST

### Fixed
- Add Row / Add Column now insert at the selection (a new row just below the selected row, a new column just to the right) instead of always appending to the end, in both the CSV and Excel editors (closes #6)

### Changed
- Excel: a mid-grid insert now shifts existing rows/columns structurally on save (POI `shiftRows`/`shiftColumns`) and re-keys pending edits, so formulas and formatting are preserved and saved cells stay aligned (rather than the edit-only save misaligning after an insert)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`); insert-at-selection and the Excel insert/edit/save/reopen cycle verified manually on device

## [0.1.7.4] - 2026-06-07 11:10 IST

### Fixed
- Excel: switching sheets now starts at the top-left instead of inheriting the previous sheet's scroll position. Both the horizontal and vertical grid scroll offsets reset when the active sheet changes (closes #3)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`); the per-sheet scroll reset is UI behavior, verified manually on device.

## [0.1.7.3] - 2026-06-07 11:03 IST

### Fixed
- PDF merge/extract tools now work on the released APKs. CI cross-compiles the native bridge (`libkern_pdf.so`) and bundles it into the package, so `QyraPdf.available` is true instead of always false. Previously the `.so` was gitignored and never built in CI, leaving the PDF tools dead on shipped builds (closes #10)

### Changed
- CI: added a reusable `build-pdf-bridge` composite action (cargo-ndk cross-compile of the `kern-bridge` crate to `arm64-v8a`/`armeabi-v7a`/`x86_64`), run by both the release and Android CI workflows before the Gradle build

### Results
- 14 tests across 5 suites, all passed (unchanged from 0.1.7.2; this release touches CI only). Native bundling is verified by the GitHub Actions run on the next tag/build.

## [0.1.7.2] - 2026-06-07 10:56 IST

### Fixed
- Editors no longer discard unsaved edits silently on back. While there are unsaved changes, both gesture/hardware back and the top-bar back arrow show a "Discard unsaved changes?" confirmation; "Stay" keeps editing, "Discard" leaves (CSV, Excel, Word, PowerPoint, EPUB) (closes #4)

### Results
- 14 tests across 5 suites, all passed (local JVM via Gradle `testDebugUnitTest`); the back-navigation guard is UI behavior, verified manually on device

## [0.1.7.1] - 2026-06-06 23:16 IST
Tests-only release; backfills the document-layer suites deferred since 0.1.4.0.

### Tests
- CSV: parse/serialize round-trip, ragged-row padding, quoting, column labels
- Excel: multi-sheet read; edit-only save preserves untouched cells and sheets
- Word: paragraph text + coarse style read; edit-only save
- PowerPoint: slide text read; edit-only save
- EPUB: spine/TOC/block parsing; edit-only save with `mimetype` stored first; DRM rejection
- Generative fixtures (sample files built in-test via POI/OpenCSV/Jsoup/zip); no binary test files committed

### Results
- 14 tests across 5 suites, all passed (15s, local JVM via Gradle `testDebugUnitTest`).

## [0.1.7.0] - 2026-06-06 22:59 IST
### Added
- File browser home screen: lists the documents in your Documents and Downloads folders (read in place, never copied)
- Recent and All-files views; pinned favorites; search by name; per-format filter chips; list/grid layout toggle
- Sort by date modified, name, size, or type (tap the active field again to reverse direction)
- Per-file actions: open, pin/unpin, share a copy, file info, and delete (with confirmation)
- Storage-access gate: requests `MANAGE_EXTERNAL_STORAGE` (API 30+) or `READ_EXTERNAL_STORAGE` (below), with a clear no-network rationale; the system file picker remains as a fallback for files elsewhere
- Pins and recents persist locally via SharedPreferences (no new dependency)

### Changed
- `DocumentIo` now reads/writes `file://` URIs directly, so editors work on browsed files as well as SAF documents
- Centralized per-format identity (hue + short tag) in `FormatStyle`, shared by the browser
- Added a `FileProvider` so "Share a copy" can hand other apps a read-only copy

### Fixed
- Storage permissions are now requested at launch (with a rationale) and files opened from the browser save via direct path. Previously the permissions were declared but never requested, so direct-path saves silently failed (closes #5)

### Results
- Verified by manual and on-device testing over USB. No automated test suite in this release (suites remain batched, deferred from 0.1.4.0).

## [0.1.6.0] - 2026-06-06 22:25 IST
### Added
- EPUB editor: open an `.epub`, read it chapter by chapter, edit chapter text in place, save in place, and export a copy
- Table-of-contents sheet (from the EPUB3 nav or EPUB2 NCX) to jump to any chapter, plus prev/next chapter navigation and a `chapter n / total` indicator
- Pinch-to-zoom on the chapter page
- Editing is at block granularity (paragraphs and headings via Jsoup); saving re-opens the original archive and rewrites only edited chapter files, preserving every other entry, the `mimetype` (stored first), images, CSS, and metadata. An edited block's inline formatting collapses to plain text (the same tradeoff as Word paragraphs)
- DRM-protected EPUBs are detected and reported as non-editable (font-obfuscation-only archives are still editable)

### Changed
- `DocumentFormat.EPUB` now routes to the EPUB editor (previously fell through to the PDF route)

### Results
- Verified by manual and on-device testing over USB. No automated test suite in this release (suites remain batched, deferred from 0.1.4.0).

## [0.1.5.0] - 2026-06-06 13:28 IST
### Added
- PDF viewer (Android framework `PdfRenderer`): open a PDF, scroll through pages, pinch-to-zoom, a page indicator, and export a copy. Viewing needs no native code.
- PDF tools backed by a native bridge to Qyra's `lopdf` engine:
  - Merge: append other PDFs to the open one and save the combined file
  - Extract pages: save a 1-based page range as a new PDF
- Native bridge `dev.kern.pdfbridge.QyraPdf` (JNI) over a new standalone `kern-bridge` crate in the Qyra fork (depends only on `lopdf` + `jni`; merge/split logic ported from Qyra's commands). When the engine library is absent, the tools degrade gracefully instead of crashing.
- Note: only the `arm64-v8a` engine library is bundled so far (other ABIs build from the same crate); split is currently single-range to single-file (multi-file per-page split lands later).

### Changed
- Replaced the placeholder PDF bridge stub (`MuPdfBridge`) with the working `QyraPdf` bridge; the PDF route now opens the real viewer instead of a stub surface.
- Gradle: native library loading via `jniLibs/` plus ABI filters (`arm64-v8a`, `armeabi-v7a`, `x86_64`).

### Results
- Verified by manual and on-device testing over USB (arm64 device). No automated test suite in this release (suites remain batched, deferred from 0.1.4.0).

## [0.1.4.0] - 2026-06-05 19:24 IST
### Added
- PowerPoint editor (.pptx via Apache POI): open, navigate slides, edit each slide's text boxes, save in place, and export a copy
- Pinch-to-zoom on the slide
- Note: text editing only (POI cannot render slide graphics on Android); saving replaces only edited text shapes and preserves the rest

## [0.1.3.0] - 2026-06-05 19:14 IST
### Added
- Word editor (.docx via Apache POI): open, view, and edit paragraph text on a page, save in place, and export a copy
- Headings/title paragraphs are shown with their style; saving replaces only edited paragraphs and preserves the rest
- Pinch-to-zoom on the document page

### Changed
- Extracted a shared editor chrome (`EditorChrome`: top bar, save state, save/export) now used by the Word editor (and the upcoming slide editor)

## [0.1.2.0] - 2026-06-05 18:53 IST
### Added
- Excel editor (.xlsx via Apache POI): open, view, edit cells, save in place, and export a copy
- Multi-sheet workbooks: switch between sheets via a sheet bar; edits are tracked per sheet
- Formula cells display their cached value (no recalculation in alpha); saving preserves untouched cells, formulas, and formatting

### Changed
- Extracted a shared grid-editor UI (`GridEditorScreen`) now used by both the CSV and Excel editors
- Pinch-to-zoom in the spreadsheet grid (CSV and Excel); a reusable gesture that will extend to the other editors

## [0.1.1.0] - 2026-06-05 18:33 IST
### Added
- CSV editor: open a document via the system file picker, view it as a scrollable grid, edit cells, and save in place
- Export a copy (Save as) via the system create-document picker
- Add row and add column
- Shared document I/O (read/write at the `content://` URI) and an editor ViewModel pattern, reused by the upcoming Office editors
- "Open file" action on the home screen (no storage permission required)

### Results
- Verified by manual and on-device testing over USB. No automated test suite in this release (suites are batched after 0.1.4.0).

## [0.1.0.0] - 2026-06-05 18:12 IST
### Added
- Project scaffold: Gradle (Kotlin DSL) with a version catalog, Kotlin, and Jetpack Compose; package `dev.kern`, min API 26 / target 35
- Single-Activity app with a Compose `NavHost`: file browser home plus per-format editor screens (CSV, Excel, Word, PowerPoint, PDF), with EPUB recognized and routed
- "Open with" intent filters and format routing for spreadsheets, documents, presentations, PDF, and EPUB
- Zero network permissions, enforced in the manifest and by a lint rule; storage access scoped toward Documents and Downloads
- Material 3 theme with light and dark variants
- Kern brand mark and an adaptive (vector) launcher icon
- Apache POI and OpenCSV dependencies for Office and CSV formats
- Native PDF bridge scaffold (JNI declarations)
- R8/ProGuard baseline rules
- GitHub Actions CI that builds the debug APK and uploads it as an artifact
- README (logo and tech badges), CONTRIBUTING, and sample documents for every supported format

### Results
- Build: `assembleDebug` green; app launches on emulator/device (verified in Android Studio). No automated tests in this release.