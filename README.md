<p align="center">
  <img src="brand/kern-lockup.png" alt="Kern Android" width="400">
</p>

# Kern Android
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Java](https://img.shields.io/badge/Java-17-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Android](https://img.shields.io/badge/Android-8.0+-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-BOM%202026.05.01-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Material 3](https://img.shields.io/badge/Material%203-757575?style=flat-square&logo=materialdesign&logoColor=white)](https://m3.material.io/)
[![Navigation Compose](https://img.shields.io/badge/Navigation%20Compose-2.8.3-4285F4?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/jetpack/compose/navigation)
[![Gradle](https://img.shields.io/badge/Gradle-8.11.1-02303A?style=flat-square&logo=gradle&logoColor=white)](https://gradle.org/)
[![AGP](https://img.shields.io/badge/Android%20Gradle%20Plugin-8.9.3-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/build/releases/gradle-plugin)
[![Apache POI](https://img.shields.io/badge/Apache%20POI-5.5.1-D22128?style=flat-square&logo=apache&logoColor=white)](https://poi.apache.org/)
[![OpenCSV](https://img.shields.io/badge/OpenCSV-5.12.0-08427B?style=flat-square)](https://opencsv.sourceforge.net/)
[![KaTeX](https://img.shields.io/badge/KaTeX-0.19.0-329894?style=flat-square)](https://katex.org/)
[![Mermaid](https://img.shields.io/badge/Mermaid-12.2.0-FF3670?style=flat-square&logo=mermaid&logoColor=white)](https://mermaid.js.org/)
[![elkjs](https://img.shields.io/badge/elkjs-0.12.1-2C5F8A?style=flat-square)](https://github.com/kieler/elkjs)
[![highlight.js](https://img.shields.io/badge/highlight.js-11.12.0-2F3337?style=flat-square)](https://highlightjs.org/)
[![kernkraft](https://img.shields.io/badge/kernkraft-0.3.0.0-DEA584?style=flat-square&logo=rust&logoColor=white)](https://github.com/verycareful/kernkraft)
[![Version](https://img.shields.io/github/v/tag/verycareful/kern-android?style=flat-square&label=version&color=3F5B8B&sort=date)](https://github.com/verycareful/kern-android/tags)
[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-A42E2B?style=flat-square)](LICENSE)
[![Status: Active](https://img.shields.io/badge/Status-Active-brightgreen?style=flat-square)](.)

<!-- OpenCSV, KaTeX, elkjs and highlight.js have no shields.io logos. Swap these plain badges for logo badges if logos become available. -->

A privacy-first, fully offline, open-source Android document toolkit.
No cloud sync. No data collection. No network access. Completely free. AGPL-3.0.

Kern Android is in early alpha.

## What Kern Android does

Kern Android integrates with Android's "Open with" system, so any file on your device - in Downloads, Documents, or anywhere else - can be opened directly in Kern Android. There is no separate app folder and no syncing. Kern Android reads and writes files in place; your files stay yours, on your device.

## Document formats

Kern Android works with common document types:

- Spreadsheets - `.xlsx`, `.csv`
- Documents - `.docx`
- Presentations - `.pptx`, `.pptm`, `.ppsx`, `.ppsm`, `.potx`, `.potm`; the older `.ppt`, `.pps` and `.pot` open and are saved as a new `.pptx`, never over the original. Presentations can be password protected, exported as PDF or as PNG and JPEG pictures, and printed as slides, handouts, notes pages or an outline
- PDF - `.pdf`
- EPUB - `.epub`
- Markdown - `.md`, `.markdown` (and `.mdown`, `.mkd`, `.mkdn`, `.mdwn`, `.mdx`), with a rendered preview
- Plain text - `.txt`, `.rst`, `.org`
- Code - source and config files (`.kt`, `.rs`, `.py`, `.json`, `.toml` and many more), coloured by their language, with syntax errors underlined and listed above the text for about 20 common languages and for JSON, TOML, YAML and XML

## Presentations, books and spelling

Presentations are drawn and edited by Kern's own engine, with no other office software involved:

- text, shapes, pictures, tables, charts, SmartArt, equations, ink, comments, masters, themes, headers and footers
- 3-D effects and 3-D models (`.glb`)
- a slide show with animations, transitions including Morph, sound, video, captions, a pen and laser, and a presenter view for a second screen
- macros, which run only after you have seen the code and what it asks for, and can be undone in one step

EPUB books can be read and edited, with their pictures, tables, styles and chapters, and new PowerPoint, PDF, EPUB, Word, Excel and text files can be created. Spelling is checked in every editor against built-in British and American English dictionaries, or a Hunspell dictionary you pick.

Where Kern differs from PowerPoint, or does less:

- Kern does not have Microsoft's fonts. Calibri, Cambria, Arial, Times New Roman and Courier New are drawn with typefaces of the same widths, and a presentation that uses another font the phone lacks may break its lines differently. Kern says which fonts it replaced.
- Animation and transition directions cannot be chosen, and the motion paths that can be added are four straight lines.
- Of ActiveX controls, only command buttons, labels and text boxes work: a text box can be typed into, and a click on a button or label runs its macro. Their other events do not run, they cannot be moved or deleted, and other controls show as pictures.
- Macros cannot run programs, open files or reach outside the presentation.

## Accessibility

With a screen reader such as TalkBack, a slide is read object by object in reading order, by each object's description and text, and an object can be selected while editing. The slide show says each slide as it arrives, and offers next, previous and end as actions. Books are read as text, and can be walked heading by heading. Editor bars stay on screen while a screen reader, Switch Access or a hardware keyboard is in use.

Charts, SmartArt and pictures are read by their descriptions, so one without a description is heard only by its name. The show reads all of a slide's text, including text an animation has yet to bring in.

## Languages

Kern Android's interface comes in 130 languages, English included, and many of them can also be picked in regional variants. Choose one in Settings > Language; on Android 13 and later the system's per app language screen offers the same list.

Every translation was generated by a machine (a large language model). For 41 languages the result is less certain: the language list marks them `Low confidence`, and the language screen says the text may read oddly. When the phone itself is set to one of the least certain, Kern asks once whether to keep that language or use English.

Kern's bundled fonts are made for the Latin alphabet. A letter they lack comes from the phone's own fonts, so in many languages some or all of the text is drawn in the phone's typeface.

These stay in English in every language:

- licence texts and the content of the Notices screen
- messages that come from the PDF engine or from a library, shown as they were written
- placeholder text written into new documents
- file name suffixes Kern adds, such as `(original).pdf`
- format names (`PDF`, `EPUB`, `Markdown`)

Kern's own screens follow the direction of the chosen language, right to left for Arabic, Hebrew, Urdu and the others written that way. A document's text follows the direction saved in the file, whatever language the interface is in.

See [docs/localization.md](docs/localization.md) for how translations are built and checked.

To correct a translation, or to review your language, open an issue with the [Translation form](https://github.com/verycareful/kern-android/issues/new?template=translation.yml). Questions go in [Discussions > Translations](https://github.com/verycareful/kern-android/discussions/categories/translations), and [CONTRIBUTING.md](CONTRIBUTING.md#translations) says how to send a fix as a pull request.

## Tech stack

- **Language:** Kotlin + Jetpack Compose
- **Office formats:** Apache POI (xlsx, docx) + OpenCSV
- **Presentations:** drawn and edited by kernkraft's slides engine through the native bridge
- **Markdown:** rendered by kernkraft through the native bridge (CommonMark with the GitHub extensions); the preview bundles KaTeX (maths), Mermaid (diagrams) and highlight.js (code), all running offline
- **Code colours and syntax errors:** kernkraft, through the native bridge: tree-sitter grammars, bat's colour rules and ports of CodeMirror's modes; files over 200 000 characters stay uncoloured
- **Markdown preview:** [KaTeX](https://katex.org/) (MIT), [Mermaid](https://mermaid.js.org/) (MIT),
and [highlight.js](https://highlightjs.org/) (BSD-3-Clause) ship inside the app under
`assets/preview/`, copied from kernkraft's preview bundle at build time; their licence texts go
to `licenses/preview/`. The [gemoji](https://github.com/wooorm/gemoji) shortcode list (MIT) is
inside kernkraft, and its notice is in kernkraft's. Mermaid is built by `scripts/mermaid/build.mjs` with
[elkjs](https://github.com/kieler/elkjs) 0.12.1, used under GPL-3.0-or-later (it is also offered
under EPL-2.0); the licences of everything in that bundle are in
`licenses/preview/Mermaid-bundle-NOTICES.txt`.

**PDF engine:** [kernkraft](https://github.com/verycareful/kernkraft), a Rust PDF library, through a JNI/NDK bridge (AGPL-3.0)
- **License:** AGPL-3.0
- **Min Android API:** 26 (Android 8.0+)

## Permissions

Kern Android requests:
- `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` (older Android versions)
- `READ_MEDIA_*` (Android 13+)
- `MANAGE_EXTERNAL_STORAGE` - guided toward Documents and Downloads
- "Open with" intent filters for supported document types

No network permissions. Ever.

## Project structure

```
kern-android/
├── src/
│   ├── browser/          # File browser + "Open with" intent handling
│   ├── editors/          # One module per format (csv, epub, excel, markdown, pdf, pptx, text, word)
│   ├── i18n/             # Language registry, app language, text helpers
│   ├── pdf-bridge/       # Native PDF bridge (JNI/NDK)
│   ├── settings/         # Settings, language screen, notices
│   └── shared/           # Theme, shared UI, utilities
├── res/                  # Android resources (launcher icon, themes, strings)
├── tests/                # Mirrors src/ structure
├── docs/                 # Architecture notes
├── brand/                # Logo assets
├── config/               # Lint configuration
├── scripts/              # Dev tooling
└── sample-files/         # Sample documents
```

## Versioning

This project uses an `A.B.C.D` version scheme. Released versions are tagged in git: the current version is whatever the version badge above shows (see the [tags](https://github.com/verycareful/kern-android/tags)).

## Getting started

```bash
git clone https://github.com/verycareful/kern-android.git
```

Open the folder in Android Studio and press Run. Studio provisions the matching Gradle version (8.11.x, pinned in `gradle/wrapper/gradle-wrapper.properties`) automatically. Prebuilt APKs are attached to each [GitHub Release](https://github.com/verycareful/kern-android/releases), and debug APKs to the CI run artifacts.

Each release has two APKs. `kern-<version>.apk` is the full app. `kern-<version>-lite.apk` is a smaller download without the tree-sitter grammars: code files in about 20 common languages (Rust, Python, Java, C++ and so on) open without colours or error marks, and everything else is the same. Both are the same app to Android, so either installs over the other and keeps the settings.

See [docs/architecture.md](docs/architecture.md) for system design and [CONTRIBUTING.md](CONTRIBUTING.md) for contributor guidelines.

## License

Copyright © 2026 Sricharan Suresh (github.com/verycareful)

Kern Android is licensed under the **[GNU Affero General Public License v3.0](https://www.gnu.org/licenses/agpl-3.0.html)**.
You may use, study, modify and redistribute it freely. Any derivative work must
also be released under AGPL-3.0, including its source. Unlike the plain GPL, the
AGPL extends that obligation to network use: if you run a modified version and
let others interact with it over a network, you must offer them the source of
your modified version.

Kern Android requests no network permissions, so the network clause is unlikely to bite
in normal use. It applies to anyone who forks Kern Android and adds networking.

See the [LICENSE](LICENSE) file for the full license text.

**Markdown preview:** [KaTeX](https://katex.org/) (MIT), [Mermaid](https://mermaid.js.org/) (MIT),
and [highlight.js](https://highlightjs.org/) (BSD-3-Clause) ship inside the app under
`assets/preview/`, copied from kernkraft's preview bundle at build time; their licence texts go
to `licenses/preview/`. The [gemoji](https://github.com/wooorm/gemoji) shortcode list (MIT) is
inside kernkraft, and its notice is in kernkraft's. Mermaid is built by `scripts/mermaid/build.mjs` with
[elkjs](https://github.com/kieler/elkjs) 0.12.1, used under GPL-3.0-or-later (it is also offered
under EPL-2.0); the licences of everything in that bundle are in
`licenses/preview/Mermaid-bundle-NOTICES.txt`.

**PDF engine:** [kernkraft](https://github.com/verycareful/kernkraft) through a Rust JNI/NDK
bridge, licensed AGPL-3.0 like Kern Android. The data kernkraft bundles and the Rust
crates it links carry their own licences, listed in `licenses/kernkraft/` and in the
app's notices.
