# Contributing to Kern Android

Bug reports, fixes, features, tests and documentation are all welcome. This file
covers how to report a problem, how to send a change, and the rules a change has to
meet before it is merged.

## Licence

Kern Android is licensed under AGPL-3.0, and contributions are accepted under the same
licence: inbound equals outbound. By opening a pull request you agree that your
change is released under AGPL-3.0 as part of Kern Android, and you confirm that you have
the right to submit it. You keep the copyright on what you wrote.

Code copied from another project has to come under a licence compatible with
AGPL-3.0, and the pull request has to say where it came from. A new bundled file
(a font, a script, a library) also needs a line in `licenses/index.tsv`, so that it
appears under Settings > Notices.

## Reporting a bug

Open an issue with the **Bug report** form. The form asks for:

- **Kern version**, from Settings > About > Version (for example `0.1.14.1`).
- **Android version and device.**
- **File type**, and **how the file was opened**: from Kern's own file browser, with
  "Open with" from another app (name the app: Gmail, Files, Drive), or through the
  system file picker. Many bugs depend on this, because each route hands Kern the
  file differently.
- **Steps to reproduce**, starting from a fresh launch of Kern.
- **What you expected** and **what happened**, with the exact text of any error.

Attach a screenshot or the file itself when you can share it. If the file is private,
say so and describe it instead (its size, how it was made, what it contains).

One problem per issue. Write the title as the symptom and where it shows, for
example `Word: bold text loses its formatting after Replace all`. Put the version in
the body, not the title.

An issue that has too little to act on gets the `Needs info` label and a question.
It may be closed if the details do not follow; reopening it with them is welcome.

Security problems are different: do not open a public issue. See
[SECURITY.md](SECURITY.md).

## Requesting a feature

Open an issue with the **Feature request** form. Start from the problem: what you
were trying to do, and where Kern stopped you. A proposed design is optional.
`PDF: dark mode` cannot be acted on; `PDF: reading at night, white pages are too
bright` can, because it says what the change is for.

## Translations

Kern's interface text was translated by a machine. If you speak one of its
languages, corrections are welcome, from a single word to a review of the whole
language.

- **One correction, or an offer to review a language**: open an issue with the
  **Translation** form. Give the text as Kern shows it and what it should say.
- **A question, or a term that affects several languages** (how to write `Theme`,
  whether to translate a technical word): post in
  [Discussions > Translations](https://github.com/verycareful/kern-android/discussions/categories/translations).
- **The fix itself**: a pull request is welcome. A language's text is in
  `res/values-<qualifier>/strings.xml`; the English it translates, with a comment
  on each entry saying where it appears, is in `res/values/strings.xml`.

A translation keeps every placeholder (`%1$s`, `%2$d`), never translates `Kern` or a
format name, and leaves the text listed under "What stays in English" in
[docs/localization.md](docs/localization.md) untouched. That file says how folders
are named and what the validator checks. Run the language tests before opening the
pull request: `gradle testDebugUnitTest --tests 'dev.kern.i18n.*'`.

Say in the pull request how well you know the language. Each change is checked
against the English and the validator, so a reviewer may ask about a word they cannot
read.

## Labels

Maintainers set labels when triaging. Suggesting them in a report is welcome.

- **Type**: `bug`, `enhancement`, `documentation`, `performance`, `question`,
  `translation`.
- **Area**: `csv`, `excel`, `word`, `pptx`, `pdf`, `epub`, `markdown`, `text`,
  `browser` (the file browser and opening files from other apps), `settings`.
- **Severity**, on bugs only, exactly one:
  - `critical`: a file is corrupted or lost on save, or Kern crashes on a main path
    (opening, editing or saving a supported file).
  - `high`: a main feature does not work and there is no reasonable workaround.
  - `medium`: a clear failure with a workaround.
  - `low`: cosmetic or minor.

## Sending a change

1. Fork the repository and branch from `main`. Name the branch for the change:
   `fix/word-replace-formatting`, `feat/csv-sort`.
2. A bug fix can go straight to a pull request. A feature, or any change to how an
   editor behaves, needs an issue first, so that the design is agreed before the work
   starts.
3. Make the change, with tests where it touches format handling (see below).
4. Run the unit tests and lint, and make sure both pass:
   `gradle testDebugUnitTest lintDebug` with Gradle 8.11, or the same tasks from
   Android Studio. CI runs these on every pull request.
5. Open the pull request against `main`. Describe what changed and why, and link the
   issue.

Do not change the version. Version strings, `CHANGELOG.md` and releases are handled
by the maintainer when the change is merged.

Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/):
`type(scope): summary`, with the scope naming the area.

```
fix(word): keep bold and italic through Replace all
feat(csv): sort by a column
test(excel): formula cells across inserted rows
docs(architecture): describe the PDF text layer
```

### Know what you submit

Read every line of your change before you submit it, and be able to explain why each
line is there. Whatever produced the code (you, a generator, an AI tool, another
project), you are the one submitting it, and review questions go to you. A pull
request whose author cannot answer for its contents is closed.

## Rules for code

These hold everywhere in Kern Android. A change that breaks one is not merged.

- **No network.** Kern Android has zero network permissions and makes no network requests:
  no analytics, telemetry, crash reporting, font or script loading from the web.
  Everything works offline. A web link in a document opens in another app, and only
  after the user confirms.
- **Files are edited in place.** Kern Android reads and writes a document where it lives and
  keeps no app folder of documents. The copies it makes are working copies in the cache and
  recovery copies of unsaved presentation changes, removed once saved or given up.
- **No `java.awt` on Android.** Android has no `java.awt.geom`. An Apache POI call
  that returns or builds a `Rectangle2D`, `Dimension` or `Point2D` compiles and then
  crashes on the device. Read geometry from the XML beans instead.
- **PDF bridge changes are discussed first.** `src/pdf-bridge/` calls into a native
  library shared with another project. Open an issue before changing it.
- **Tests come with format handling.** New or changed code that reads, writes or
  edits a document format comes with unit tests. Test files mirror the source:
  `src/editors/csv/CsvParser.kt` is tested in `tests/editors/csv/CsvParserTest.kt`.
- **Comments explain the code as it stands**: how it works, why it is there, what
  breaks without it. What changed, when, and why it changed belong in the commit
  message and the pull request, not in a comment.
- **No em dashes and no double hyphens** in code, comments, documentation, commit
  messages or pull request text. Use a colon, a comma, parentheses or two sentences.
- Follow the Kotlin conventions: `PascalCase` classes, `camelCase` functions and
  variables, packages under `dev.kern`.

## Good first issues

Issues labelled `good first issue` are small and self-contained. Comment on one
before starting, so that two people do not work on it at once.
